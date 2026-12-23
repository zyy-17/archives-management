"""预导入 80 张样本并通过真实后端 /api/file/upload 接口入库，留 20 张清单供现场演示。

支持断点续传（默认跳过数据库已 ARCHIVED 的文件名，绝不重复建版本）。
严格只读访问 100张（学号单独编号）/100张/，绝不修改或删除任何原文件。
"""

from __future__ import annotations

import argparse
import json
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

SAMPLES_DIR = Path(r"D:\develop\java\archives-management\100张（学号单独编号）\100张")
DEMO_LIST_MD = Path(r"D:\develop\java\archives-management\docs\demo-20-files.md")
IMPORT_REPORT_MD = Path(r"D:\develop\java\archives-management\docs\import-report.md")


def post_json(url: str, payload: dict) -> dict:
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers={"Content-Type": "application/json"}, method="POST")
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def get_json(url: str, token: str) -> dict:
    req = urllib.request.Request(url, headers={"Authorization": f"Bearer {token}"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def upload_multipart(url: str, token: str, file_path: Path) -> dict:
    boundary = "----ArchivesSeedBoundary7MA4YWxkTrZu0gW"
    parts: list[bytes] = []

    def add_field(name: str, value: str) -> None:
        parts.append(
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"{name}\"\r\n\r\n{value}\r\n".encode("utf-8")
        )

    add_field("mode", "AUTO_OCR")
    add_field("docType", "TRANSCRIPT")

    file_bytes = file_path.read_bytes()
    parts.append(
        (
            f"--{boundary}\r\n"
            f"Content-Disposition: form-data; name=\"files\"; filename=\"{file_path.name}\"\r\n"
            f"Content-Type: image/jpeg\r\n\r\n"
        ).encode("utf-8")
        + file_bytes
        + b"\r\n"
    )
    parts.append(f"--{boundary}--\r\n".encode("utf-8"))
    body = b"".join(parts)

    req = urllib.request.Request(
        url,
        data=body,
        headers={
            "Authorization": f"Bearer {token}",
            "Content-Type": f"multipart/form-data; boundary={boundary}",
        },
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=180) as resp:
        return json.loads(resp.read().decode("utf-8"))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", default="http://127.0.0.1:8080")
    parser.add_argument("--admin-user", default="admin")
    parser.add_argument("--admin-pass", default="admin")
    parser.add_argument("--count", type=int, default=80)
    args = parser.parse_args()

    all_files = sorted(SAMPLES_DIR.glob("*.jpg"))
    if len(all_files) < args.count:
        print(f"样本不足 {args.count} 张，实际找到 {len(all_files)} 张", flush=True)
        sys.exit(1)

    seed_files = all_files[: args.count]
    demo_files = all_files[args.count :]

    DEMO_LIST_MD.parent.mkdir(parents=True, exist_ok=True)
    demo_lines = [
        f"# 预留现场演示上传文件清单（共 {len(demo_files)} 张）",
        "",
        f"原始目录：`{SAMPLES_DIR}`（只读未改动）",
        "",
        "| 序号 | 文件名 | 大小 | 建议演示用途 |",
        "| :---: | :--- | :---: | :--- |",
    ]
    for i, f in enumerate(demo_files, 1):
        demo_lines.append(f"| {i} | `{f.name}` | {f.stat().st_size / 1024 / 1024:.2f} MB | 自动识别归档 / 打包 ZIP 批量演示 |")
    DEMO_LIST_MD.write_text("\n".join(demo_lines), encoding="utf-8")
    print(f"已写出预留清单: {DEMO_LIST_MD} ({len(demo_files)} 张)", flush=True)

    login_resp = post_json(f"{args.base_url}/api/auth/login", {"username": args.admin_user, "password": args.admin_pass})
    token = login_resp["data"]["token"]

    existing = get_json(f"{args.base_url}/api/file/uploads?status=ARCHIVED", token).get("data") or []
    archived_names = {item.get("originalName") for item in existing if item.get("originalName")}
    print(f"检测到已归档文件 {len(archived_names)} 张，将自动跳过（断点续传）", flush=True)

    t0 = time.perf_counter()
    archived = 0
    skipped = 0
    failed: list[tuple[str, str, str]] = []
    for idx, f in enumerate(seed_files, 1):
        if f.name in archived_names:
            skipped += 1
            archived += 1
            continue
        try:
            resp = upload_multipart(f"{args.base_url}/api/file/upload", token, f)
            item = (resp.get("data") or [{}])[0]
            status = item.get("status", "UNKNOWN")
            if status == "ARCHIVED":
                archived += 1
            else:
                failed.append((f.name, status, item.get("remark", "")))
            if idx <= 25 or idx % 5 == 0 or status != "ARCHIVED":
                print(
                    f"[{idx:2d}/{len(seed_files)}] {f.name} -> {status} ({item.get('studentNo') or '-'} {item.get('studentName') or ''})",
                    flush=True,
                )
        except urllib.error.HTTPError as e:
            msg = e.read().decode("utf-8", errors="ignore")
            failed.append((f.name, f"HTTP_{e.code}", msg[:160]))
            print(f"[{idx:2d}/{len(seed_files)}] {f.name} -> HTTP {e.code}", flush=True)
        except Exception as e:
            failed.append((f.name, "ERROR", str(e)[:160]))
            print(f"[{idx:2d}/{len(seed_files)}] {f.name} -> ERROR {e}", flush=True)

    elapsed = time.perf_counter() - t0
    new_cnt = len(seed_files) - skipped
    rep = [
        "# 80 张样本预导入报告",
        "",
        f"- **计划总数**：{len(seed_files)} 张（本次跳过已归档 {skipped} 张，新导入 {new_cnt} 张）",
        f"- **最终归档成功**：**{archived}/{len(seed_files)}**（{archived / len(seed_files) * 100:.1f}%）",
        f"- **未识别/失败**：{len(failed)} 张",
        f"- **预留现场演示**：{len(demo_files)} 张（详见 `docs/demo-20-files.md`）",
        f"- **本次耗时**：{elapsed:.1f} s",
        "",
    ]
    if failed:
        rep.extend(["## 需人工处理清单", "", "| 文件名 | 状态 | 说明 |", "| :--- | :--- | :--- |"])
        for name, st, msg in failed:
            rep.append(f"| `{name}` | `{st}` | {msg} |")
    else:
        rep.append("全部 80 张均已自动识别归档成功！")

    IMPORT_REPORT_MD.write_text("\n".join(rep), encoding="utf-8")
    print(f"\n导入完成！累计归档 {archived}/{len(seed_files)}，本次耗时 {elapsed:.1f}s，报告: {IMPORT_REPORT_MD}", flush=True)


if __name__ == "__main__":
    main()
