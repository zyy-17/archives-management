"""学生成绩单 OCR 解析器（双区域 ROI 裁剪 + 整图兜底）。

针对高校标准横版学生成绩单（存档）版式优化：
1. 头部元数据区：学号、姓名、性别、学院、专业、班级、入学日期、学制
2. 右下学业汇总区：获得总学分、平均学分绩、GPA、必修/公选/任选/选修、CET4、CET6、体测
若头部未提取到有效学号，自动退回整图缩放 OCR 兜底。
"""

from __future__ import annotations

import re
import time
from typing import Any

import numpy as np
from PIL import Image, ImageOps


def _normalize_text(text: str) -> str:
    """统一标点与空白，降低 OCR 全半角误差。"""
    s = text.replace("\u3000", " ").replace("：", ":").replace("，", ",").replace("；", ";")
    s = s.replace("（", "(").replace("）", ")").replace("·", ".")
    s = re.sub(r"[ \t]+", " ", s).strip()
    return s


def _group_ocr_lines(result: list[Any] | None, y_tol_ratio: float = 0.55) -> list[dict[str, Any]]:
    """将 RapidOCR 返回的框按行聚合、行内从左到右排序，便于锚点正则提取。"""
    if not result:
        return []

    items: list[dict[str, Any]] = []
    for entry in result:
        if not entry or len(entry) < 3:
            continue
        box, text, score = entry[0], str(entry[1]).strip(), float(entry[2])
        if not text:
            continue
        xs = [p[0] for p in box]
        ys = [p[1] for p in box]
        x_min, x_max = float(min(xs)), float(max(xs))
        y_min, y_max = float(min(ys)), float(max(ys))
        items.append(
            {
                "text": text,
                "score": score,
                "x_min": x_min,
                "x_max": x_max,
                "y_mid": (y_min + y_max) / 2.0,
                "height": max(1.0, y_max - y_min),
            }
        )

    if not items:
        return []

    items.sort(key=lambda d: (d["y_mid"], d["x_min"]))
    median_h = float(np.median([d["height"] for d in items]))
    y_tol = max(8.0, median_h * y_tol_ratio)

    rows: list[list[dict[str, Any]]] = []
    for it in items:
        if not rows or abs(it["y_mid"] - rows[-1][0]["y_mid"]) > y_tol:
            rows.append([it])
        else:
            rows[-1].append(it)

    lines: list[dict[str, Any]] = []
    for row in rows:
        row.sort(key=lambda d: d["x_min"])
        joined = _normalize_text(" ".join(d["text"] for d in row))
        avg_score = sum(d["score"] for d in row) / len(row)
        lines.append({"text": joined, "score": round(avg_score, 4), "items": row})
    return lines


def _extract_date(raw: str | None) -> str | None:
    if not raw:
        return None
    s = raw.strip()
    m = re.search(r"(\d{4})[-/.年]?(\d{2})[-/.月]?(\d{2})", s)
    if not m:
        return None
    y, mo, d = int(m.group(1)), int(m.group(2)), int(m.group(3))
    if 1990 <= y <= 2099 and 1 <= mo <= 12 and 1 <= d <= 31:
        return f"{y:04d}-{mo:02d}-{d:02d}"
    return None


def _to_float(raw: str | None, min_val: float = 0.0, max_val: float = 1000.0) -> float | None:
    if not raw:
        return None
    try:
        v = float(raw)
        if min_val <= v <= max_val:
            return round(v, 2)
    except ValueError:
        return None
    return None


def _to_int(raw: str | None, min_val: int = 0, max_val: int = 1000) -> int | None:
    if not raw:
        return None
    try:
        v = int(float(raw))
        if min_val <= v <= max_val:
            return v
    except ValueError:
        return None
    return None


def _parse_header(lines: list[dict[str, Any]]) -> dict[str, Any]:
    """从头部文本行提取学生基本信息。"""
    joined = "\n".join(line["text"] for line in lines)
    # 优先挑选含“学号”的行合并解析，避免标题/日期干扰
    target = " ".join(line["text"] for line in lines if "学号" in line["text"] or "姓名" in line["text"])
    if not target:
        target = joined.replace("\n", " ")

    # 归一化常见 OCR 形近错字与偶发插空格标签
    target = re.sub(r"入\s*学\s*[日口目白]\s*期", "入学日期", target)
    target = re.sub(r"学\s*号", "学号", target)
    target = re.sub(r"姓\s*名", "姓名", target)
    target = re.sub(r"性\s*[别另]", "性别", target)
    target = re.sub(r"学\s*院", "学院", target)
    target = re.sub(r"专\s*业", "专业", target)
    target = re.sub(r"班\s*[级极]", "班级", target)
    target = re.sub(r"学\s*[制利]", "学制", target)

    def grab(pattern: str) -> str | None:
        m = re.search(pattern, target)
        if not m:
            return None
        val = m.group(1).strip(" :;,、。")
        return val or None

    student_no = grab(r"学号\s*[: ]*\s*(\d{6,15})")
    name = grab(r"姓名\s*[: ]*\s*([^\s:;,]+?)(?=\s*(?:性别|学院|专业|班级|入学日期|学制)|$)")
    gender_raw = grab(r"性别\s*[: ]*\s*(男|女)")
    college = grab(r"学院\s*[: ]*\s*(.+?)(?=\s*(?:专业|班级|入学日期|学制)|$)")
    major = grab(r"专业\s*[: ]*\s*(.+?)(?=\s*(?:班级|入学日期|学制)|$)")
    class_name = grab(r"班级\s*[: ]*\s*(.+?)(?=\s*(?:入学日期|学制)|$)")
    enroll_raw = grab(r"入学日期\s*[: ]*\s*(\d{4}[-/.年]?\d{2}[-/.月]?\d{2})")
    duration_raw = grab(r"学制\s*[: ]*\s*(\d+\s*年?)")

    # 兜底：偶发 OCR 把“学院”或“入学日期”后字段贴合没有空格
    if name:
        name = re.sub(r"(性别|学院).*", "", name).strip() or None
    if class_name:
        class_name = re.sub(r"\s*入学.*", "", class_name).strip() or None
    if duration_raw and duration_raw.isdigit():
        duration_raw = f"{duration_raw}年"

    return {
        "studentNo": student_no,
        "name": name,
        "gender": gender_raw,
        "college": college,
        "major": major,
        "className": class_name,
        "enrollmentDate": _extract_date(enroll_raw),
        "duration": duration_raw,
    }


def _parse_summary(lines: list[dict[str, Any]]) -> dict[str, Any]:
    """从右下汇总区提取总学分、平均学分绩、GPA、四六级、体测。"""
    text = " ".join(line["text"] for line in lines)
    text = text.replace("平均学分积", "平均学分绩").replace("GP A", "GPA")
    text = re.sub(r"CET\s*[-_ ]?\s*4", "CET4", text, flags=re.IGNORECASE)
    text = re.sub(r"CET\s*[-_ ]?\s*6", "CET6", text, flags=re.IGNORECASE)

    def m_first(pattern: str) -> str | None:
        m = re.search(pattern, text, flags=re.IGNORECASE)
        return m.group(1) if m else None

    total_credits = _to_float(m_first(r"(?:获得)?总学分\s*[: ]*\s*(\d+(?:\.\d+)?)"), 0, 500)
    avg_score = _to_float(m_first(r"平均学分绩\s*[: ]*\s*(\d+(?:\.\d+)?)"), 0, 100)
    gpa = _to_float(m_first(r"GPA\s*[: ]*\s*(\d+(?:\.\d+)?)(?:\s*/\s*\d+(?:\.\d+)?)?"), 0, 5.0)
    cet4 = _to_int(m_first(r"CET4\s*[: ]*\s*(\d{3})"), 200, 710)
    cet6 = _to_int(m_first(r"CET6\s*[: ]*\s*(\d{3})"), 200, 710)
    pe_score = _to_float(m_first(r"体测\s*[: ]*\s*(\d+(?:\.\d+)?)"), 0, 120)

    # 额外提取标题与学分分类，仅存 ocr_raw_json 便于后续扩展
    return {
        "totalCredits": total_credits,
        "avgScore": avg_score,
        "gpa": gpa,
        "cet4Score": cet4,
        "cet6Score": cet6,
        "peScore": pe_score,
    }


def _crop_ratio(img: Image.Image, x1: float, y1: float, x2: float, y2: float, max_width: int = 0) -> np.ndarray:
    w, h = img.size
    box = (
        max(0, int(w * x1)),
        max(0, int(h * y1)),
        min(w, int(w * x2)),
        min(h, int(h * y2)),
    )
    cropped = img.crop(box).convert("RGB")
    if max_width > 0 and cropped.width > max_width:
        scale = max_width / float(cropped.width)
        cropped = cropped.resize((max_width, max(1, int(cropped.height * scale))), Image.Resampling.BILINEAR)
    return np.array(cropped)[:, :, ::-1].copy()  # RGB -> BGR for RapidOCR/OpenCV


def _run_ocr(ocr_engine: Any, arr: np.ndarray, use_cls: bool = False) -> list[Any] | None:
    try:
        res, _ = ocr_engine(arr, use_cls=use_cls)
    except TypeError:
        res, _ = ocr_engine(arr)
    return res


def _resize_max_side(img: Image.Image, max_side: int = 1800) -> np.ndarray:
    w, h = img.size
    scale = min(1.0, max_side / float(max(w, h)))
    target = img.convert("RGB")
    if scale < 1.0:
        target = target.resize((int(w * scale), int(h * scale)), Image.Resampling.BILINEAR)
    return np.array(target)[:, :, ::-1].copy()


def _calc_confidence(lines: list[dict[str, Any]], parsed: dict[str, Any]) -> float:
    if not lines:
        return 0.0
    line_avg = sum(l["score"] for l in lines) / len(lines)
    required = ["studentNo", "name", "college", "major", "className"]
    completeness = sum(1 for k in required if parsed.get(k)) / len(required)
    return round(min(1.0, line_avg * 0.65 + completeness * 0.35), 4)


def parse_transcript_image(ocr_engine: Any, img: Image.Image) -> dict[str, Any]:
    """执行成绩单图片 OCR 解析并输出统一结构化字典。"""
    t0 = time.perf_counter()
    img = ImageOps.exif_transpose(img).convert("RGB")
    strategy = "roi"
    warnings: list[str] = []

    # 1. 紧凑头部元数据区（只含学号~学制一行，大幅减少检测与识别开销）
    header_arr = _crop_ratio(img, 0.00, 0.068, 1.00, 0.118, max_width=1600)
    header_lines = _group_ocr_lines(_run_ocr(ocr_engine, header_arr, use_cls=False))
    header_data = _parse_header(header_lines)

    # 若紧凑区域缺关键元数据，略微放宽头部区域再试
    if not header_data.get("studentNo") or not header_data.get("enrollmentDate"):
        header_wide = _crop_ratio(img, 0.00, 0.03, 1.00, 0.15, max_width=1600)
        wide_lines = _group_ocr_lines(_run_ocr(ocr_engine, header_wide, use_cls=False))
        wide_data = _parse_header(wide_lines)
        for k, v in wide_data.items():
            if not header_data.get(k) and v:
                header_data[k] = v
        if wide_lines and wide_data.get("studentNo"):
            header_lines = wide_lines

    # 2. 若仍未识别到学号，退回整图缩放识别兜底（开启方向分类）
    full_lines: list[dict[str, Any]] = []
    if not header_data.get("studentNo"):
        strategy = "fallback_full"
        warnings.append("头部 ROI 未提取到学号，已自动触发整图 OCR 兜底")
        full_arr = _resize_max_side(img, 1600)
        full_lines = _group_ocr_lines(_run_ocr(ocr_engine, full_arr, use_cls=True))
        header_data = _parse_header(full_lines)

    # 3. 紧凑右下学业汇总区（兜底时复用整图文本避免二次耗时）
    if strategy == "fallback_full" and full_lines:
        summary_lines = full_lines
        summary_data = _parse_summary(summary_lines)
    else:
        summary_arr = _crop_ratio(img, 0.62, 0.48, 0.98, 0.80, max_width=860)
        summary_lines = _group_ocr_lines(_run_ocr(ocr_engine, summary_arr, use_cls=False))
        summary_data = _parse_summary(summary_lines)
        # 若右下未识别出总学分或 GPA，补裁紧凑中右区域重试（避免扫描大半张表拖慢）
        if summary_data.get("totalCredits") is None and summary_data.get("gpa") is None:
            alt_arr = _crop_ratio(img, 0.34, 0.50, 0.98, 0.84, max_width=800)
            alt_lines = _group_ocr_lines(_run_ocr(ocr_engine, alt_arr, use_cls=False))
            alt_summary = _parse_summary(alt_lines)
            for k, v in alt_summary.items():
                if summary_data.get(k) is None and v is not None:
                    summary_data[k] = v
            if any(v is not None for v in alt_summary.values()):
                summary_lines = alt_lines
                warnings.append("右下汇总区未命中关键指标，已扩宽至中右区域重试")

    parsed = {**header_data, **summary_data}
    for key, label in [
        ("studentNo", "学号"),
        ("name", "姓名"),
        ("college", "学院"),
        ("major", "专业"),
        ("className", "班级"),
    ]:
        if not parsed.get(key):
            warnings.append(f"缺失字段: {label}")

    all_lines = header_lines + summary_lines if strategy == "roi" else full_lines
    confidence = _calc_confidence(all_lines, parsed)
    elapsed_ms = int((time.perf_counter() - t0) * 1000)

    return {
        "ok": bool(parsed.get("studentNo")),
        "strategy": strategy,
        "confidence": confidence,
        "elapsedMs": elapsed_ms,
        "parsed": parsed,
        "warnings": warnings,
        "rawHeaderLines": [l["text"] for l in header_lines],
        "rawSummaryLines": [l["text"] for l in summary_lines],
    }
