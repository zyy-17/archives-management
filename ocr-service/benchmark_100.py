"""只读压测脚本：并行扫描 100 张成绩单 JPG 并生成 docs/ocr-benchmark.md。

严格只读访问样本目录，绝不修改或移动任何原文件。
"""

from __future__ import annotations

import json
import sys
import time
from concurrent.futures import ProcessPoolExecutor, as_completed
from pathlib import Path

from PIL import Image
from rapidocr_onnxruntime import RapidOCR

from parser import parse_transcript_image

SAMPLES_DIR = Path(r"D:\develop\java\archives-management\100张（学号单独编号）\100张")
REPORT_PATH = Path(r"D:\develop\java\archives-management\docs\ocr-benchmark.md")
JSON_PATH = Path(r"D:\develop\java\archives-management\docs\ocr-benchmark-detail.json")

FIELDS = [
    ("studentNo", "学号"),
    ("name", "姓名"),
    ("gender", "性别"),
    ("college", "学院"),
    ("major", "专业"),
    ("className", "班级"),
    ("enrollmentDate", "入学日期"),
    ("duration", "学制"),
    ("totalCredits", "总学分"),
    ("avgScore", "平均学分绩"),
    ("gpa", "GPA"),
    ("cet4Score", "CET4"),
    ("cet6Score", "CET6"),
    ("peScore", "体测"),
]

_WORKER_ENGINE: RapidOCR | None = None


def _init_worker() -> None:
    global _WORKER_ENGINE
    _WORKER_ENGINE = RapidOCR(intra_op_num_threads=2)


def _process_one(path_str: str) -> dict:
    p = Path(path_str)
    with Image.open(p) as img:
        res = parse_transcript_image(_WORKER_ENGINE, img)
    res["file"] = p.name
    return res


def main() -> None:
    limit = int(sys.argv[1]) if len(sys.argv) > 1 else 0
    workers = int(sys.argv[2]) if len(sys.argv) > 2 else 4
    files = sorted(SAMPLES_DIR.glob("*.jpg"))
    if limit > 0:
        files = files[:limit]
    if not files:
        print(f"未找到 JPG 文件: {SAMPLES_DIR}", flush=True)
        sys.exit(1)

    print(f"开始并行压测 {len(files)} 张成绩单（workers={workers}，只读）...", flush=True)
    t_all = time.perf_counter()
    results_map: dict[str, dict] = {}
    done = 0
    with ProcessPoolExecutor(max_workers=workers, initializer=_init_worker) as ex:
        futs = {ex.submit(_process_one, str(f)): f.name for f in files}
        for fut in as_completed(futs):
            res = fut.result()
            results_map[res["file"]] = res
            done += 1
            p = res["parsed"]
            if done <= 3 or done % 10 == 0 or not res["ok"] or any("缺失字段" in w for w in res["warnings"]):
                print(
                    f"[{done:3d}/{len(files)}] {res['file']} | {res['strategy']:13s} | "
                    f"{res['elapsedMs']:4d}ms | conf={res['confidence']:.3f} | "
                    f"学号={p.get('studentNo')} 姓名={p.get('name')} 入学={p.get('enrollmentDate')} GPA={p.get('gpa')}",
                    flush=True,
                )

    results = [results_map[f.name] for f in files]
    total_sec = time.perf_counter() - t_all
    n = len(results)
    avg_ms = sum(r["elapsedMs"] for r in results) / n
    fallback_cnt = sum(1 for r in results if r["strategy"] != "roi")
    ok_cnt = sum(1 for r in results if r["ok"])

    sno_map: dict[str, list[str]] = {}
    for r in results:
        sno = r["parsed"].get("studentNo")
        if sno:
            sno_map.setdefault(sno, []).append(r["file"])
    dups = {k: v for k, v in sno_map.items() if len(v) > 1}

    REPORT_PATH.parent.mkdir(parents=True, exist_ok=True)
    JSON_PATH.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")

    lines: list[str] = [
        "# RapidOCR 成绩单样本实测报告（优化后）",
        "",
        f"- **测试样本数**：{n} 张（只读扫描，原文件未修改）",
        f"- **并行总耗时**：{total_sec:.1f} s（workers={workers}，单张算法耗时均值 **{avg_ms:.0f} ms**，吞吐约 **{total_sec/n:.2f} s/张**）",
        f"- **学号识别成功**：**{ok_cnt}/{n}**（{ok_cnt/n*100:.1f}%）",
        f"- **触发整图兜底**：{fallback_cnt} 张",
        f"- **识别出重复学号**：{len(dups)} 组",
        "",
        "## 各字段提取成功率",
        "",
        "| 字段 | 提取成功数 | 成功率 | 说明 |",
        "| :--- | :---: | :---: | :--- |",
    ]
    for key, label in FIELDS:
        cnt = sum(1 for r in results if r["parsed"].get(key) is not None and r["parsed"].get(key) != "")
        note = "非人人必有（如未考六级）" if key in ("cet4Score", "cet6Score", "peScore") else ""
        lines.append(f"| {label} (`{key}`) | {cnt}/{n} | {cnt/n*100:.1f}% | {note} |")

    anomalies = [r for r in results if (not r["ok"]) or any("缺失字段" in w for w in r["warnings"]) or r["strategy"] != "roi" or not r["parsed"].get("enrollmentDate")]
    lines.extend(["", f"## 需关注样本（共 {len(anomalies)} 张）", ""])
    if not anomalies:
        lines.append("全部样本必需字段与入学日期均完整命中，无异常！")
    else:
        lines.append("| 文件名 | 策略 | 置信度 | 学号 | 入学日期 | 告警 |")
        lines.append("| :--- | :--- | :---: | :--- | :--- | :--- |")
        for r in anomalies[:50]:
            sno = r["parsed"].get("studentNo") or "-"
            ed = r["parsed"].get("enrollmentDate") or "-"
            warns = "；".join(r["warnings"])
            lines.append(f"| `{r['file']}` | `{r['strategy']}` | {r['confidence']:.3f} | `{sno}` | `{ed}` | {warns} |")

    if dups:
        lines.extend(["", "## 重复学号提醒", ""])
        for sno, flist in dups.items():
            lines.append(f"- `{sno}`: {', '.join(flist)}")

    first = results[0]
    lines.extend([
        "",
        f"## 首张样本核验（`{first['file']}`）",
        "",
        f"- 策略：`{first['strategy']}`，耗时：`{first['elapsedMs']} ms`，置信度：`{first['confidence']}`",
        f"- 原始头部行：`{' | '.join(first['rawHeaderLines'])}`",
        f"- 原始汇总行：`{' | '.join(first['rawSummaryLines'])}`",
        f"- 解析结果：`{json.dumps(first['parsed'], ensure_ascii=False)}`",
        "",
    ])

    REPORT_PATH.write_text("\n".join(lines), encoding="utf-8")
    print(f"\n全量压测完成！总耗时 {total_sec:.1f}s，学号成功 {ok_cnt}/{n}，报告: {REPORT_PATH}", flush=True)


if __name__ == "__main__":
    main()
