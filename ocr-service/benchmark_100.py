"""只读压测脚本：并行扫描 100 张成绩单 JPG 并生成 docs/ocr-benchmark.md。

严格只读访问样本目录，绝不修改或移动任何原文件。
"""

from __future__ import annotations

import argparse
import csv
import json
import sys
import time
from concurrent.futures import ProcessPoolExecutor, as_completed
from pathlib import Path

from PIL import Image
from rapidocr_onnxruntime import RapidOCR

from parser import parse_transcript_image

REPO_ROOT = Path(__file__).resolve().parent.parent
DEFAULT_SAMPLES_DIR = REPO_ROOT / "samples"
REPORT_PATH = REPO_ROOT / "docs" / "ocr-benchmark.md"
JSON_PATH = REPO_ROOT / "docs" / "ocr-benchmark-detail.json"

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


def _load_ground_truth(samples_dir: Path) -> dict[str, str]:
    csv_path = samples_dir / "_本班名单.csv"
    if not csv_path.exists():
        return {}
    gt: dict[str, str] = {}
    with csv_path.open("r", encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            sno = (row.get("学号") or "").strip()
            name = (row.get("姓名") or "").strip()
            if sno:
                gt[sno] = name
    return gt


def main() -> None:
    ap = argparse.ArgumentParser(description="只读压测成绩单 OCR 样本并生成报告")
    ap.add_argument("--dir", type=Path, default=DEFAULT_SAMPLES_DIR, help="样本图片目录")
    ap.add_argument("--limit", type=int, default=0, help="仅测试前 N 张（0 表示全量）")
    ap.add_argument("--workers", type=int, default=4, help="并行进程数")
    args = ap.parse_args()

    samples_dir: Path = args.dir
    limit: int = args.limit
    workers: int = args.workers
    files = sorted(samples_dir.glob("*.jpg")) + sorted(samples_dir.glob("*.png"))
    if limit > 0:
        files = files[:limit]
    if not files:
        print(f"未找到 JPG/PNG 文件: {samples_dir}", flush=True)
        sys.exit(1)
    ground_truth = _load_ground_truth(samples_dir)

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

    if ground_truth:
        exact_ok = 0
        name_mismatch: list[str] = []
        not_in_gt: list[str] = []
        matched_snos: set[str] = set()
        for r in results:
            sno = (r["parsed"].get("studentNo") or "").strip()
            name = (r["parsed"].get("name") or "").strip()
            if not sno:
                continue
            if sno in ground_truth:
                matched_snos.add(sno)
                if name == ground_truth[sno]:
                    exact_ok += 1
                else:
                    name_mismatch.append(f"`{r['file']}`: 学号 `{sno}` 识别姓名=`{name}` ≠ 名单=`{ground_truth[sno]}`")
            else:
                not_in_gt.append(f"`{r['file']}`: 识别学号=`{sno}` 姓名=`{name}`（不在名单中）")
        missing_gt = sorted(set(ground_truth.keys()) - matched_snos)
        lines.extend([
            "",
            "## 真值比对（`_本班名单.csv`）",
            "",
            f"- **名单总数**：{len(ground_truth)} 人",
            f"- **学号命中名单**：**{len(matched_snos)}/{len(ground_truth)}**",
            f"- **学号+姓名双完全匹配**：**{exact_ok}/{len(ground_truth)}**（{exact_ok/len(ground_truth)*100:.1f}%）",
        ])
        if name_mismatch:
            lines.extend(["", "### 姓名不匹配", ""])
            lines.extend(f"- {m}" for m in name_mismatch)
        if not_in_gt:
            lines.extend(["", "### 识别学号不在名单中", ""])
            lines.extend(f"- {m}" for m in not_in_gt)
        if missing_gt:
            lines.extend(["", f"### 名单中未被匹配到的学号（{len(missing_gt)} 个）", ""])
            lines.extend(f"- `{s}`（{ground_truth[s]}）" for s in missing_gt)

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
