"""学生成绩单解析器（PDF 原生表格/文本直抽 + 竖版/横版 ROI OCR + 整图兜底）。

支持两类常见版式：
1. 标准电子 PDF（PyMuPDF 原生表格/文本提取，零 OCR 误差、毫秒级）
2. 扫描件/照片：
   - 横版学生成绩单（存档）：紧凑头部 ROI + 右下学业汇总 ROI
   - 竖版学生成绩卡（表格型）：顶部基本信息与学分汇总区域 ROI
若 ROI 未提取到有效学号，自动退回整图缩放 OCR 兜底。
"""

from __future__ import annotations

import re
import time
from typing import Any

import numpy as np
from PIL import Image, ImageOps

from preprocess import deskew_pil_image, enhance_bgr_for_ocr

_KNOWN_STOP_LABELS_LIST = [
    "姓名", "学号", "性别", "院系", "学院", "专业", "班级", "民族",
    "入学日期", "入学时间", "毕业时间", "学制", "出生日期", "身份证号",
    "政治面貌", "已修总学分", "获得总学分", "总学分",
    "必修学分", "公选学分", "限选学分", "任选学分", "选修学分",
    "学年学期", "课程名",
]


def _stop_except(*exclude: str) -> str:
    labels = [x for x in _KNOWN_STOP_LABELS_LIST if x not in exclude]
    return rf"(?=\s*(?:{'|'.join(labels)})(?:\s*[: ]|$)|$)"

_LABEL_KEY_SET = {
    "姓名", "学号", "性别", "院系", "学院", "专业", "班级", "民族",
    "入学日期", "入学时间", "毕业时间", "学制", "出生日期", "身份证号",
    "政治面貌", "已修总学分", "获得总学分", "总学分", "必修学分",
    "公选学分", "限选学分", "任选学分", "选修学分", "平均学分绩",
    "平均学分积", "平均学分绩点", "GPA", "CET4", "CET6", "体测",
}


def _normalize_text(text: str) -> str:
    """统一标点与空白，降低 OCR 全半角误差。"""
    s = text.replace("\u3000", " ").replace("：", ":").replace("，", ",").replace("；", ";")
    s = s.replace("（", "(").replace("）", ")").replace("·", ".")
    s = re.sub(r"[ \t]+", " ", s).strip()
    return s


def _mask_sensitive(text: str) -> str:
    """脱敏身份证号等敏感长数字，避免明文写入调试日志字段。"""
    return re.sub(r"(?<!\d)\d{15,17}[\dXx](?!\d)", "[ID_MASKED]", text)


def _clean_label(raw: str) -> str:
    s = _normalize_text(raw).replace(" ", "").replace(":", "")
    s = re.sub(r"入[学]?[日口目白]期", "入学日期", s)
    return s


def _normalize_duration(raw: str | None) -> str | None:
    if not raw:
        return None
    m = re.search(r"(\d+)\s*(年)?", raw.strip())
    if not m:
        return None
    return f"{m.group(1)}年"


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
    if m:
        y, mo, d = int(m.group(1)), int(m.group(2)), int(m.group(3))
        if 1990 <= y <= 2099 and 1 <= mo <= 12 and 1 <= d <= 31:
            return f"{y:04d}-{mo:02d}-{d:02d}"
    m6 = re.search(r"(?<!\d)(\d{4})[-/.年]?(\d{2})(?!\d)", s)
    if m6:
        y, mo = int(m6.group(1)), int(m6.group(2))
        if 1990 <= y <= 2099 and 1 <= mo <= 12:
            return f"{y:04d}-{mo:02d}-01"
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
    """从头部文本行提取学生基本信息（兼容横版单行与竖版表格）。"""
    joined = "\n".join(line["text"] for line in lines)
    relevant = [
        line["text"]
        for line in lines
        if any(k in line["text"].replace(" ", "") for k in ("学号", "姓名", "院系", "学院", "专业", "班级", "入学", "学制"))
    ]
    target = " ".join(relevant) if relevant else joined.replace("\n", " ")

    # 归一化常见 OCR 形近错字与偶发插空格标签
    target = re.sub(r"入\s*学\s*[日口目白]\s*期", "入学日期", target)
    target = re.sub(r"入\s*学\s*时\s*间", "入学时间", target)
    target = re.sub(r"毕\s*业\s*时\s*间", "毕业时间", target)
    target = re.sub(r"出\s*生\s*日\s*期", "出生日期", target)
    target = re.sub(r"身\s*份\s*证\s*号", "身份证号", target)
    target = re.sub(r"政\s*治\s*面\s*貌", "政治面貌", target)
    target = re.sub(r"院\s*系", "院系", target)
    target = re.sub(r"学\s*号", "学号", target)
    target = re.sub(r"姓\s*名", "姓名", target)
    target = re.sub(r"性\s*[别另]", "性别", target)
    target = re.sub(r"学\s*院", "学院", target)
    target = re.sub(r"专\s*业", "专业", target)
    target = re.sub(r"班\s*[级极]", "班级", target)
    target = re.sub(r"民\s*族", "民族", target)
    target = re.sub(r"学\s*[制利]", "学制", target)

    def grab(pattern: str) -> str | None:
        m = re.search(pattern, target)
        if not m:
            return None
        val = m.group(1).strip(" :;,、。")
        if not val or _clean_label(val) in _LABEL_KEY_SET:
            return None
        return val

    student_no = grab(r"学号\s*[: ]*\s*(\d{6,15})")
    name = grab(rf"姓名\s*[: ]*\s*([^\s:;,]+?){_stop_except('姓名')}")
    gender_raw = grab(r"性别\s*[: ]*\s*(男|女)")
    college = grab(rf"(?:学院|院系)\s*[: ]*\s*(.+?){_stop_except('学院', '院系')}")
    major = grab(rf"专业\s*[: ]*\s*(.+?){_stop_except('专业')}")
    class_name = grab(rf"班级\s*[: ]*\s*(.+?){_stop_except('班级')}")
    enroll_raw = grab(r"(?:入学日期|入学时间)\s*[: ]*\s*(\d{4}[-/.年]?\d{2}(?:[-/.月]?\d{2})?)")
    duration_raw = grab(r"学制\s*[: ]*\s*(\d+\s*年?)")

    # 兜底：偶发 OCR 把标签贴合没有空格
    if name:
        name = re.sub(r"(性别|学院|院系|学号|民族).*", "", name).strip() or None
    if college:
        college = re.sub(r"(专业|班级|姓名|学号).*", "", college).strip() or None
    if class_name:
        class_name = re.sub(r"\s*(?:入学|姓名|学号|民族|毕业).*", "", class_name).strip() or None

    return {
        "studentNo": student_no,
        "name": name,
        "gender": gender_raw,
        "college": college,
        "major": major,
        "className": class_name,
        "enrollmentDate": _extract_date(enroll_raw),
        "duration": _normalize_duration(duration_raw),
    }


def _parse_summary(lines: list[dict[str, Any]]) -> dict[str, Any]:
    """从汇总区提取总学分、平均学分绩、GPA、四六级、体测。"""
    text = " ".join(line["text"] for line in lines)
    text = text.replace("平均学分积", "平均学分绩").replace("GP A", "GPA")
    text = re.sub(r"CET\s*[-_ ]?\s*4", "CET4", text, flags=re.IGNORECASE)
    text = re.sub(r"CET\s*[-_ ]?\s*6", "CET6", text, flags=re.IGNORECASE)

    def m_first(pattern: str) -> str | None:
        m = re.search(pattern, text, flags=re.IGNORECASE)
        return m.group(1) if m else None

    total_credits = _to_float(m_first(r"(?:已修|获得)?总学分\s*[: ]*\s*(\d+(?:\.\d+)?)"), 0, 500)
    avg_score = _to_float(m_first(r"平均学分绩(?!点)\s*[: ]*\s*(\d+(?:\.\d+)?)"), 0, 100)
    gpa = _to_float(m_first(r"(?:GPA|平均学分绩点)\s*[: ]*\s*(\d+(?:\.\d+)?)(?:\s*/\s*\d+(?:\.\d+)?)?"), 0, 5.0)
    cet4 = _to_int(m_first(r"CET4\s*[: ]*\s*(\d{3})"), 200, 710)
    cet6 = _to_int(m_first(r"CET6\s*[: ]*\s*(\d{3})"), 200, 710)
    pe_score = _to_float(m_first(r"体测\s*[: ]*\s*(\d+(?:\.\d+)?)"), 0, 120)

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


def _finalize_result(
    strategy: str,
    parsed: dict[str, Any],
    header_lines: list[str],
    summary_lines: list[str],
    all_line_dicts: list[dict[str, Any]],
    warnings: list[str],
    t0: float,
    native_pdf: bool = False,
    preprocess_applied: list[str] | None = None,
) -> dict[str, Any]:
    for key, label in [
        ("studentNo", "学号"),
        ("name", "姓名"),
        ("college", "学院"),
        ("major", "专业"),
        ("className", "班级"),
    ]:
        if not parsed.get(key):
            warnings.append(f"缺失字段: {label}")

    if native_pdf:
        required = ["studentNo", "name", "college", "major", "className"]
        completeness = sum(1 for k in required if parsed.get(k)) / len(required)
        confidence = round(min(1.0, 0.65 + completeness * 0.35), 4)
    else:
        confidence = _calc_confidence(all_line_dicts, parsed)

    elapsed_ms = int((time.perf_counter() - t0) * 1000)
    return {
        "ok": bool(parsed.get("studentNo") and parsed.get("name")),
        "strategy": strategy,
        "confidence": confidence,
        "elapsedMs": elapsed_ms,
        "parsed": parsed,
        "warnings": warnings,
        "preprocessApplied": preprocess_applied or [],
        "rawHeaderLines": [_mask_sensitive(s) for s in header_lines],
        "rawSummaryLines": [_mask_sensitive(s) for s in summary_lines],
    }


def _extract_kv_from_tables(page: Any) -> tuple[dict[str, str], list[str]]:
    """从原生 PDF 表格单元格按相邻键值对提取，杜绝跨列串读。"""
    kv: dict[str, str] = {}
    row_texts: list[str] = []
    try:
        finder = page.find_tables()
    except Exception:
        return kv, row_texts

    for table in getattr(finder, "tables", []) or []:
        rows = table.extract() or []
        for row in rows:
            # 仅去掉合并产生的 None，保留空字符串 '' 作为空白值占位，避免错位
            cells = [_normalize_text(str(c)).replace("\n", " ") for c in row if c is not None]
            if not any(cells):
                continue
            joined_clean = " ".join(c for c in cells if c)
            if "学年学期" in joined_clean and "课程名" in joined_clean.replace(" ", ""):
                break
            row_texts.append(joined_clean)
            i = 0
            while i < len(cells):
                key = _clean_label(cells[i])
                if key in _LABEL_KEY_SET:
                    val = ""
                    if i + 1 < len(cells):
                        nxt = cells[i + 1].strip()
                        if nxt and _clean_label(nxt) not in _LABEL_KEY_SET:
                            val = nxt
                            i += 2
                        else:
                            i += 1
                    else:
                        i += 1
                    if val and key not in kv:
                        kv[key] = val
                else:
                    i += 1
    return kv, row_texts


def _kv_to_parsed(kv: dict[str, str]) -> dict[str, Any]:
    def first_val(*keys: str) -> str | None:
        for k in keys:
            v = kv.get(k)
            if v and v.strip():
                return v.strip()
        return None

    sno_raw = first_val("学号")
    sno_match = re.search(r"(\d{6,15})", sno_raw) if sno_raw else None
    gender_raw = first_val("性别")
    gender = gender_raw if gender_raw in ("男", "女") else None

    return {
        "studentNo": sno_match.group(1) if sno_match else None,
        "name": first_val("姓名"),
        "gender": gender,
        "college": first_val("学院", "院系"),
        "major": first_val("专业"),
        "className": first_val("班级"),
        "enrollmentDate": _extract_date(first_val("入学日期", "入学时间")),
        "duration": _normalize_duration(first_val("学制")),
        "totalCredits": _to_float(first_val("已修总学分", "获得总学分", "总学分"), 0, 500),
        "avgScore": _to_float(first_val("平均学分绩", "平均学分积"), 0, 100),
        "gpa": _to_float(first_val("GPA", "平均学分绩点"), 0, 5.0),
        "cet4Score": _to_int(first_val("CET4"), 200, 710),
        "cet6Score": _to_int(first_val("CET6"), 200, 710),
        "peScore": _to_float(first_val("体测"), 0, 120),
    }


def parse_transcript_pdf_bytes(data: bytes) -> dict[str, Any] | None:
    """对含原生文字层的电子 PDF 直接抽取表格/文本；若无文字层或关键字段不足则返回 None 交由 OCR 兜底。"""
    import fitz  # PyMuPDF

    t0 = time.perf_counter()
    doc = fitz.open(stream=data, filetype="pdf")
    try:
        if doc.page_count == 0:
            return None
        page = doc[0]
        raw_text = (page.get_text("text") or "").strip()
        if len(raw_text) < 20:
            return None

        # 1. 优先尝试原生表格单元格配对
        kv, table_rows = _extract_kv_from_tables(page)
        parsed = _kv_to_parsed(kv)
        if parsed.get("studentNo") and parsed.get("name"):
            return _finalize_result(
                strategy="pdf_table",
                parsed=parsed,
                header_lines=table_rows[:8],
                summary_lines=[],
                all_line_dicts=[],
                warnings=[],
                t0=t0,
                native_pdf=True,
            )

        # 2. 非表格型电子 PDF：按文本行正则兜底
        text_lines = [
            {"text": _normalize_text(line), "score": 1.0, "items": []}
            for line in raw_text.splitlines()
            if line.strip()
        ]
        header_data = _parse_header(text_lines)
        summary_data = _parse_summary(text_lines)
        merged = {**header_data, **summary_data}
        if merged.get("studentNo") and merged.get("name"):
            return _finalize_result(
                strategy="pdf_text",
                parsed=merged,
                header_lines=[l["text"] for l in text_lines[:15]],
                summary_lines=[],
                all_line_dicts=[],
                warnings=[],
                t0=t0,
                native_pdf=True,
            )
        return None
    finally:
        doc.close()


def parse_transcript_image(ocr_engine: Any, img: Image.Image) -> dict[str, Any]:
    """执行成绩单图片 OCR 解析并输出统一结构化字典（兼容横版与竖版表格及自适应图像预处理）。"""
    t0 = time.perf_counter()
    img = ImageOps.exif_transpose(img).convert("RGB")
    strategy = "roi"
    warnings: list[str] = []
    preprocess_applied: list[str] = []

    # 1. 自适应倾斜矫正（仅 0.8°~15° 明显倾斜且线条方向集中时触发）
    img, skew_angle = deskew_pil_image(img)
    if skew_angle != 0.0:
        preprocess_applied.append(f"deskew({skew_angle:+.2f}°)")

    def _prep_ocr(arr: np.ndarray) -> np.ndarray:
        out, steps = enhance_bgr_for_ocr(arr)
        for st in steps:
            if st not in preprocess_applied:
                preprocess_applied.append(st)
        return out

    is_portrait = img.height > img.width

    header_lines: list[dict[str, Any]] = []
    summary_lines: list[dict[str, Any]] = []
    full_lines: list[dict[str, Any]] = []
    header_data: dict[str, Any] = {}
    summary_data: dict[str, Any] = {}

    if is_portrait:
        # 竖版表格型成绩卡（顶部 2%~28% 集中包含院系/姓名/学号/入学时间/学制与学分汇总）
        top_arr = _prep_ocr(_crop_ratio(img, 0.00, 0.02, 1.00, 0.28, max_width=2000))
        header_lines = _group_ocr_lines(_run_ocr(ocr_engine, top_arr, use_cls=False))
        header_data = _parse_header(header_lines)
        summary_data = _parse_summary(header_lines)
        summary_lines = header_lines

        if not header_data.get("studentNo") or not header_data.get("name"):
            strategy = "fallback_full"
            warnings.append("竖版顶部 ROI 未提全学号/姓名，已自动触发整图 OCR 兜底")
            full_arr = _prep_ocr(_resize_max_side(img, 2000))
            full_lines = _group_ocr_lines(_run_ocr(ocr_engine, full_arr, use_cls=True))
            header_data = _parse_header(full_lines)
            summary_data = _parse_summary(full_lines)
    else:
        # 横版学生成绩单（存档）：紧凑头部元数据区
        header_arr = _prep_ocr(_crop_ratio(img, 0.00, 0.068, 1.00, 0.118, max_width=2000))
        header_lines = _group_ocr_lines(_run_ocr(ocr_engine, header_arr, use_cls=False))
        header_data = _parse_header(header_lines)

        if not header_data.get("studentNo") or not header_data.get("enrollmentDate"):
            header_wide = _prep_ocr(_crop_ratio(img, 0.00, 0.03, 1.00, 0.15, max_width=2000))
            wide_lines = _group_ocr_lines(_run_ocr(ocr_engine, header_wide, use_cls=False))
            wide_data = _parse_header(wide_lines)
            for k, v in wide_data.items():
                if not header_data.get(k) and v:
                    header_data[k] = v
            if wide_lines and wide_data.get("studentNo"):
                header_lines = wide_lines

        if not header_data.get("studentNo") or not header_data.get("name"):
            strategy = "fallback_full"
            warnings.append("头部 ROI 未提全学号/姓名，已自动触发整图 OCR 兜底")
            full_arr = _prep_ocr(_resize_max_side(img, 2000))
            full_lines = _group_ocr_lines(_run_ocr(ocr_engine, full_arr, use_cls=True))
            header_data = _parse_header(full_lines)

        if strategy == "fallback_full" and full_lines:
            summary_lines = full_lines
            summary_data = _parse_summary(summary_lines)
        else:
            summary_arr = _prep_ocr(_crop_ratio(img, 0.62, 0.48, 0.98, 0.80, max_width=1100))
            summary_lines = _group_ocr_lines(_run_ocr(ocr_engine, summary_arr, use_cls=False))
            summary_data = _parse_summary(summary_lines)
            if summary_data.get("totalCredits") is None and summary_data.get("gpa") is None:
                alt_arr = _prep_ocr(_crop_ratio(img, 0.34, 0.50, 0.98, 0.84, max_width=1050))
                alt_lines = _group_ocr_lines(_run_ocr(ocr_engine, alt_arr, use_cls=False))
                alt_summary = _parse_summary(alt_lines)
                for k, v in alt_summary.items():
                    if summary_data.get(k) is None and v is not None:
                        summary_data[k] = v
                if any(v is not None for v in alt_summary.values()):
                    summary_lines = alt_lines
                    warnings.append("右下汇总区未命中关键指标，已扩宽至中右区域重试")

    parsed = {**header_data, **summary_data}
    all_lines = header_lines + (summary_lines if summary_lines is not header_lines else []) if strategy == "roi" else full_lines
    raw_h = [l["text"] for l in (full_lines if strategy == "fallback_full" else header_lines)]
    raw_s = [] if (is_portrait or strategy == "fallback_full") else [l["text"] for l in summary_lines]
    return _finalize_result(
        strategy=strategy,
        parsed=parsed,
        header_lines=raw_h,
        summary_lines=raw_s,
        all_line_dicts=all_lines,
        warnings=warnings,
        t0=t0,
        native_pdf=False,
        preprocess_applied=preprocess_applied,
    )
