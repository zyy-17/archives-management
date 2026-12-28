"""学生成绩单解析器（PDF 原生表格/文本直抽 + 竖版/横版 ROI OCR + 整图兜底）。

支持两类常见版式：
1. 标准电子 PDF（PyMuPDF 原生表格/文本提取，零 OCR 误差、毫秒级）
2. 扫描件/照片：
   - 横版学生成绩单（存档）：紧凑头部 ROI + 右下学业汇总 ROI
   - 竖版学生成绩卡（表格型）：顶部基本信息与学分汇总区域 ROI
若 ROI 未提取到有效学号，自动退回整图缩放 OCR 兜底。
"""

from __future__ import annotations

import json
import re
import time
from pathlib import Path
from typing import Any

import numpy as np
from PIL import Image, ImageOps

from courses import cross_validate_summary, extract_courses_from_result
from llm_fallback import is_llm_enabled, parse_with_deepseek
from preprocess import deskew_pil_image, enhance_bgr_for_ocr

TEMPLATES_PATH = Path(__file__).resolve().parent / "templates.json"
_TEMPLATES_CACHE: list[dict[str, Any]] | None = None


def load_templates() -> list[dict[str, Any]]:
    """加载可配置多版式模板（templates.json）。"""
    global _TEMPLATES_CACHE
    if _TEMPLATES_CACHE is not None:
        return _TEMPLATES_CACHE
    try:
        data = json.loads(TEMPLATES_PATH.read_text(encoding="utf-8"))
        templates = data.get("templates") or []
        if templates:
            _TEMPLATES_CACHE = templates
            return templates
    except Exception:
        pass
    _TEMPLATES_CACHE = [
        {
            "id": "landscape_standard",
            "name": "横版标准学生成绩单（存档）",
            "orientation": "landscape",
            "headerRoi": [0.0, 0.068, 1.0, 0.118],
            "headerMaxWidth": 1800,
            "headerWideRoi": [0.0, 0.03, 1.0, 0.15],
            "headerWideMaxWidth": 1800,
            "summaryRoi": [0.62, 0.48, 0.98, 0.80],
            "summaryMaxWidth": 960,
            "summaryAltRoi": [0.34, 0.50, 0.98, 0.84],
            "summaryAltMaxWidth": 960,
            "courseRoi": [0.01, 0.118, 0.99, 0.82],
            "courseMaxWidth": 1800,
            "courseColumns": 3,
        },
        {
            "id": "portrait_card",
            "name": "竖版学生成绩卡（表格型）",
            "orientation": "portrait",
            "headerRoi": [0.0, 0.02, 1.0, 0.28],
            "headerMaxWidth": 1800,
            "summaryRoi": [0.0, 0.02, 1.0, 0.28],
            "summaryMaxWidth": 1800,
            "courseRoi": [0.0, 0.26, 1.0, 0.92],
            "courseMaxWidth": 1800,
            "courseColumns": 1,
        },
    ]
    return _TEMPLATES_CACHE


def _select_template(img: Image.Image) -> dict[str, Any]:
    want = "portrait" if img.height > img.width else "landscape"
    for tpl in load_templates():
        if tpl.get("orientation") == want:
            return tpl
    return load_templates()[0]


def _fix_numeric_homoglyphs(raw: str | None) -> str | None:
    """在纯数字/小数上下文中修正 OCR 常见形近字（O->0, l/I/|->1, S->5, B->8, Z->2）。"""
    if not raw:
        return None
    trans = str.maketrans({"O": "0", "o": "0", "D": "0", "l": "1", "I": "1", "|": "1", "S": "5", "B": "8", "Z": "2"})
    return raw.translate(trans)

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


def _group_ocr_lines(
    result: list[Any] | None,
    y_tol_ratio: float = 0.55,
    roi: tuple[float, float, float, float] | None = None,
    crop_shape: tuple[int, int] | None = None,
) -> list[dict[str, Any]]:
    """将 RapidOCR 返回的框按行聚合、行内从左到右排序，并换算归一化坐标 bbox。"""
    if not result:
        return []

    rx1, ry1, rx2, ry2 = roi if roi else (0.0, 0.0, 1.0, 1.0)
    ch, cw = crop_shape if crop_shape else (0, 0)

    items: list[dict[str, Any]] = []
    for entry in result:
        if not entry or len(entry) < 3:
            continue
        box, text, score = entry[0], str(entry[1]).strip(), float(entry[2])
        if not text:
            continue
        xs = [float(p[0]) for p in box]
        ys = [float(p[1]) for p in box]
        x_min, x_max = min(xs), max(xs)
        y_min, y_max = min(ys), max(ys)
        norm_bbox = None
        if cw > 0 and ch > 0:
            norm_bbox = [
                round(rx1 + (x_min / cw) * (rx2 - rx1), 4),
                round(ry1 + (y_min / ch) * (ry2 - ry1), 4),
                round(rx1 + (x_max / cw) * (rx2 - rx1), 4),
                round(ry1 + (y_max / ch) * (ry2 - ry1), 4),
            ]
        items.append(
            {
                "text": text,
                "score": score,
                "x_min": x_min,
                "x_max": x_max,
                "y_mid": (y_min + y_max) / 2.0,
                "height": max(1.0, y_max - y_min),
                "bbox": norm_bbox,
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
        v = float(_fix_numeric_homoglyphs(raw) or raw)
        if min_val <= v <= max_val:
            return round(v, 2)
    except ValueError:
        return None
    return None


def _to_int(raw: str | None, min_val: int = 0, max_val: int = 1000) -> int | None:
    if not raw:
        return None
    try:
        v = int(float(_fix_numeric_homoglyphs(raw) or raw))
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

    student_no_raw = grab(r"学号\s*[: ]*\s*([\dOoDlI|SBZ]{6,15})")
    student_no = _fix_numeric_homoglyphs(student_no_raw) if student_no_raw else None
    if student_no and not re.fullmatch(r"\d{6,15}", student_no):
        student_no = None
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


def _visual_width(s: str) -> float:
    """估算字符串相对显示宽度（中文约 2，ASCII/数字/标点约 1）。"""
    total = 0.0
    for ch in s:
        if "\u4e00" <= ch <= "\u9fff" or "\u3000" <= ch <= "\u303f" or "\uff00" <= ch <= "\uffef":
            total += 2.0
        else:
            total += 1.0
    return total


def _slice_bbox_for_substring(text: str, bbox: list[float] | None, start_idx: int, end_idx: int) -> list[float] | None:
    """当一个 OCR 框包含多个字段时，按字符显示宽度比例裁剪出目标字段的子框。"""
    if not bbox or len(bbox) != 4 or start_idx < 0 or end_idx <= start_idx:
        return bbox
    total_w = _visual_width(text)
    if total_w <= 0:
        return bbox
    x1, y1, x2, y2 = bbox
    prefix_w = _visual_width(text[:start_idx])
    match_w = _visual_width(text[start_idx:end_idx])
    # 给左右留一点点呼吸边距
    pad = 0.004
    sub_x1 = max(x1, x1 + (prefix_w / total_w) * (x2 - x1) - pad)
    sub_x2 = min(x2, x1 + ((prefix_w + match_w) / total_w) * (x2 - x1) + pad)
    return [round(sub_x1, 4), round(y1, 4), round(sub_x2, 4), round(y2, 4)]


def _build_field_meta(
    parsed: dict[str, Any],
    lines: list[dict[str, Any]],
) -> dict[str, dict[str, Any]]:
    """为每个已提取字段匹配源 OCR 框的置信度与精确子框 bbox [x1, y1, x2, y2]。"""
    meta: dict[str, dict[str, Any]] = {}
    all_items: list[dict[str, Any]] = []
    for ln in lines:
        for it in ln.get("items") or []:
            all_items.append(it)

    label_map = {
        "studentNo": "学号", "name": "姓名", "gender": "性别",
        "college": "学院", "major": "专业", "className": "班级",
        "enrollmentDate": "入学日期", "duration": "学制",
        "totalCredits": "总学分", "avgScore": "平均学分绩", "gpa": "GPA",
        "cet4Score": "CET4", "cet6Score": "CET6", "peScore": "体测",
    }

    for field, val in parsed.items():
        if val is None or val == "":
            continue
        needle = str(val).replace(" ", "")
        needles = [needle]
        if field == "enrollmentDate" and "-" in needle:
            needles.append(needle.replace("-", ""))
        if field in ("totalCredits", "avgScore", "peScore") and needle.endswith(".0"):
            needles.append(needle[:-2])

        kw = label_map.get(field, "")
        best_item: dict[str, Any] | None = None
        best_span: tuple[int, int] | None = None

        for it in all_items:
            raw_txt = it["text"]
            txt = raw_txt.replace("：", ":")
            for n in needles:
                if not n:
                    continue
                pos = txt.find(n)
                if pos >= 0:
                    start_pos = pos
                    end_pos = pos + len(n)
                    # 若左侧紧挨着字段标签（如 "班级:"），一并框住更清晰
                    if kw:
                        lbl_pos = txt.rfind(kw, 0, pos)
                        if lbl_pos >= 0 and (pos - lbl_pos) <= len(kw) + 3:
                            start_pos = lbl_pos
                    best_item = it
                    best_span = (start_pos, end_pos)
                    break
            if best_item:
                break

        if best_item:
            sub_bbox = (
                _slice_bbox_for_substring(best_item["text"].replace("：", ":"), best_item.get("bbox"), best_span[0], best_span[1])
                if best_span else best_item.get("bbox")
            )
            meta[field] = {
                "score": round(float(best_item["score"]), 4),
                "bbox": sub_bbox,
            }
        elif kw:
            for it in all_items:
                txt_up = it["text"].replace(" ", "").upper()
                if kw.upper() in txt_up:
                    meta[field] = {
                        "score": round(float(it["score"]), 4),
                        "bbox": it.get("bbox"),
                    }
                    break
    return meta


def _merge_missing(target: dict[str, Any], candidate: dict[str, Any]) -> None:
    """字段级合并：仅补齐 target 中为空的字段，绝不覆盖已有有效识别结果。"""
    for k, v in candidate.items():
        if (target.get(k) is None or target.get(k) == "") and (v is not None and v != ""):
            target[k] = v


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
    template_id: str | None = None,
    courses: list[dict[str, Any]] | None = None,
    cross_validation: dict[str, Any] | None = None,
    llm_comparison: dict[str, Any] | None = None,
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
        field_meta: dict[str, dict[str, Any]] = {
            k: {"score": 1.0, "bbox": None} for k, v in parsed.items() if v is not None and v != ""
        }
    else:
        confidence = _calc_confidence(all_line_dicts, parsed)
        field_meta = _build_field_meta(parsed, all_line_dicts)

    if courses is None:
        courses = []
    if cross_validation is None:
        cross_validation = cross_validate_summary(parsed, courses)

    elapsed_ms = int((time.perf_counter() - t0) * 1000)
    return {
        "ok": bool(parsed.get("studentNo") and parsed.get("name")),
        "strategy": strategy,
        "templateId": template_id or ("pdf_native" if native_pdf else "unknown"),
        "confidence": confidence,
        "elapsedMs": elapsed_ms,
        "parsed": parsed,
        "fieldMeta": field_meta,
        "courses": courses,
        "crossValidation": cross_validation,
        "llmComparison": llm_comparison,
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


def _parse_orientation_fallback(
    ocr_engine: Any,
    img: Image.Image,
    prep_fn: Any,
) -> tuple[dict[str, Any], list[dict[str, Any]], int]:
    """仅在正置整图仍未识别出学号时，尝试 90°/180°/270° 旋转试探。"""
    best_data: dict[str, Any] = {}
    best_lines: list[dict[str, Any]] = []
    best_angle = 0
    best_score = -1
    for angle in (90, 180, 270):
        rotated = img.rotate(angle, expand=True)
        arr = prep_fn(_resize_max_side(rotated, 1600))
        res = _run_ocr(ocr_engine, arr, use_cls=True)
        lines = _group_ocr_lines(res, roi=(0.0, 0.0, 1.0, 1.0), crop_shape=arr.shape[:2])
        data = _parse_header(lines)
        hits = sum(1 for k in ("studentNo", "name", "college", "major", "className") if data.get(k))
        if data.get("studentNo"):
            hits += 5
        if hits > best_score:
            best_score = hits
            best_data = data
            best_lines = lines
            best_angle = angle
        if data.get("studentNo") and data.get("name"):
            break
    return best_data, best_lines, best_angle


def _norm_compare_val(val: Any) -> str:
    if val is None or val == "":
        return ""
    s = str(val).strip()
    try:
        num = float(s)
        if num.is_integer():
            return str(int(num))
        return f"{num:.2f}".rstrip("0").rstrip(".")
    except ValueError:
        return s.replace(" ", "")


def _compare_ocr_and_llm(ocr_parsed: dict[str, Any], llm_parsed: dict[str, Any]) -> dict[str, Any]:
    diffs: list[dict[str, Any]] = []
    for k, v_llm in llm_parsed.items():
        if v_llm is None or v_llm == "":
            continue
        v_ocr = ocr_parsed.get(k)
        if v_ocr is None or v_ocr == "":
            continue
        if _norm_compare_val(v_ocr) != _norm_compare_val(v_llm):
            diffs.append({"field": k, "ocrValue": v_ocr, "llmValue": v_llm})
    return {
        "status": "DIFF" if diffs else "MATCH",
        "diffs": diffs,
        "llmParsed": llm_parsed,
    }


def parse_transcript_image(
    ocr_engine: Any,
    img: Image.Image,
    include_courses: bool = True,
) -> dict[str, Any]:
    """执行成绩单图片 OCR 解析并输出统一结构化字典（多模板 + 课程明细 + 字段定位 + 自适应预处理）。"""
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

    tpl = _select_template(img)
    template_id = str(tpl.get("id") or "landscape_standard")
    is_portrait = tpl.get("orientation") == "portrait"

    header_lines: list[dict[str, Any]] = []
    summary_lines: list[dict[str, Any]] = []
    full_lines: list[dict[str, Any]] = []
    header_data: dict[str, Any] = {}
    summary_data: dict[str, Any] = {}
    courses: list[dict[str, Any]] = []

    def _need_header_retry(d: dict[str, Any]) -> bool:
        return not all(d.get(k) for k in ("studentNo", "name", "college", "major", "className", "enrollmentDate"))

    if is_portrait:
        h_roi = tuple(tpl.get("headerRoi") or (0.00, 0.02, 1.00, 0.28))
        top_arr = _prep_ocr(_crop_ratio(img, *h_roi, max_width=int(tpl.get("headerMaxWidth") or 1800)))
        header_lines = _group_ocr_lines(_run_ocr(ocr_engine, top_arr, use_cls=False), roi=h_roi, crop_shape=top_arr.shape[:2])
        header_data = _parse_header(header_lines)
        summary_data = _parse_summary(header_lines)
        summary_lines = header_lines

        if not header_data.get("studentNo") or not header_data.get("name"):
            strategy = "fallback_full"
            warnings.append("竖版顶部 ROI 未提全学号/姓名，已自动触发整图 OCR 兜底")
            full_arr = _prep_ocr(_resize_max_side(img, 1800))
            full_lines = _group_ocr_lines(_run_ocr(ocr_engine, full_arr, use_cls=True), roi=(0.0, 0.0, 1.0, 1.0), crop_shape=full_arr.shape[:2])
            _merge_missing(header_data, _parse_header(full_lines))
            _merge_missing(summary_data, _parse_summary(full_lines))
    else:
        h_roi = tuple(tpl.get("headerRoi") or (0.00, 0.068, 1.00, 0.118))
        header_arr = _prep_ocr(_crop_ratio(img, *h_roi, max_width=int(tpl.get("headerMaxWidth") or 1800)))
        header_lines = _group_ocr_lines(_run_ocr(ocr_engine, header_arr, use_cls=False), roi=h_roi, crop_shape=header_arr.shape[:2])
        header_data = _parse_header(header_lines)

        if _need_header_retry(header_data):
            hw_roi = tuple(tpl.get("headerWideRoi") or (0.00, 0.03, 1.00, 0.15))
            header_wide = _prep_ocr(_crop_ratio(img, *hw_roi, max_width=int(tpl.get("headerWideMaxWidth") or 1800)))
            wide_lines = _group_ocr_lines(_run_ocr(ocr_engine, header_wide, use_cls=False), roi=hw_roi, crop_shape=header_wide.shape[:2])
            wide_data = _parse_header(wide_lines)
            _merge_missing(header_data, wide_data)
            if wide_lines and wide_data.get("studentNo"):
                header_lines = wide_lines

        if not header_data.get("studentNo") or not header_data.get("name"):
            strategy = "fallback_full"
            warnings.append("头部 ROI 未提全学号/姓名，已自动触发整图 OCR 兜底")
            full_arr = _prep_ocr(_resize_max_side(img, 1800))
            full_lines = _group_ocr_lines(_run_ocr(ocr_engine, full_arr, use_cls=True), roi=(0.0, 0.0, 1.0, 1.0), crop_shape=full_arr.shape[:2])
            _merge_missing(header_data, _parse_header(full_lines))

        if strategy == "fallback_full" and full_lines:
            summary_lines = full_lines
            _merge_missing(summary_data, _parse_summary(summary_lines))
        else:
            s_roi = tuple(tpl.get("summaryRoi") or (0.62, 0.48, 0.98, 0.80))
            summary_arr = _prep_ocr(_crop_ratio(img, *s_roi, max_width=int(tpl.get("summaryMaxWidth") or 960)))
            summary_lines = _group_ocr_lines(_run_ocr(ocr_engine, summary_arr, use_cls=False), roi=s_roi, crop_shape=summary_arr.shape[:2])
            summary_data = _parse_summary(summary_lines)
            if summary_data.get("totalCredits") is None and summary_data.get("gpa") is None:
                sa_roi = tuple(tpl.get("summaryAltRoi") or (0.34, 0.50, 0.98, 0.84))
                alt_arr = _prep_ocr(_crop_ratio(img, *sa_roi, max_width=int(tpl.get("summaryAltMaxWidth") or 960)))
                alt_lines = _group_ocr_lines(_run_ocr(ocr_engine, alt_arr, use_cls=False), roi=sa_roi, crop_shape=alt_arr.shape[:2])
                alt_summary = _parse_summary(alt_lines)
                _merge_missing(summary_data, alt_summary)
                if any(v is not None for v in alt_summary.values()):
                    summary_lines = alt_lines
                    warnings.append("右下汇总区未命中关键指标，已扩宽至中右区域重试")

    # 若正置整图兜底后仍无学号，触发 90/180/270° 四方向试探（对正常图片零开销）
    if not header_data.get("studentNo"):
        rot_data, rot_lines, rot_angle = _parse_orientation_fallback(ocr_engine, img, _prep_ocr)
        if rot_data.get("studentNo"):
            _merge_missing(header_data, rot_data)
            _merge_missing(summary_data, _parse_summary(rot_lines))
            full_lines = rot_lines
            strategy = f"rotate_{rot_angle}"
            preprocess_applied.append(f"rotate({rot_angle}°)")
            warnings.append(f"检测到大幅旋转，已自动按 {rot_angle}° 矫正识别")

    # 课程明细表识别 + 数学交叉校验
    if include_courses and tpl.get("courseRoi"):
        try:
            c_roi = tuple(tpl["courseRoi"])
            c_arr = _prep_ocr(_crop_ratio(img, *c_roi, max_width=int(tpl.get("courseMaxWidth") or 1800)))
            c_raw = _run_ocr(ocr_engine, c_arr, use_cls=False)
            courses = extract_courses_from_result(
                c_raw,
                roi=c_roi,
                img_size=img.size,
                crop_shape=c_arr.shape[:2],
                num_columns=int(tpl.get("courseColumns") or 3),
            )
        except Exception as exc:
            warnings.append(f"课程明细解析跳过: {exc}")

    parsed = {**header_data, **summary_data}
    all_lines = header_lines + (summary_lines if summary_lines is not header_lines else []) if strategy == "roi" else full_lines
    prelim_meta = _build_field_meta(parsed, all_lines)
    llm_comparison: dict[str, Any] | None = None

    # 可选 DeepSeek 双校验兜底：仅当核心字段缺失 OR 任一核心字段置信度 < 0.92 且已配置 Key 时触发
    # 只发送已脱敏的 OCR 文本行（绝不发送原图或明文身份证号）
    core_fields = ("studentNo", "name", "college", "major", "className")
    missing_core = [k for k in core_fields if not parsed.get(k)]
    low_conf_core = [
        k for k in core_fields
        if prelim_meta.get(k) and float(prelim_meta[k].get("score", 1.0)) < 0.92
    ]
    if (missing_core or low_conf_core) and is_llm_enabled():
        candidate_lines = full_lines if strategy.startswith(("fallback", "rotate")) else (header_lines + summary_lines)
        masked_texts = [_mask_sensitive(l["text"]) for l in candidate_lines if l.get("text")]
        llm_data, llm_err = parse_with_deepseek(masked_texts)
        if llm_data:
            llm_comparison = _compare_ocr_and_llm(parsed, llm_data)
            _merge_missing(parsed, llm_data)
            filled = [k for k in missing_core if parsed.get(k)]
            if filled:
                preprocess_applied.append("deepseek_fallback")
                warnings.append(f"已通过 DeepSeek 兜底补齐字段: {', '.join(filled)}")
            if llm_comparison["status"] == "DIFF":
                diff_names = ", ".join(d["field"] for d in llm_comparison["diffs"])
                warnings.append(f"DeepSeek 双校验发现差异字段: {diff_names}，建议人工复核")
            elif low_conf_core:
                warnings.append("DeepSeek 双校验与 OCR 结果一致")
            if filled or low_conf_core:
                strategy = f"{strategy}+llm"
        elif llm_err:
            warnings.append(f"DeepSeek 兜底跳过: {llm_err}")

    cv_res = cross_validate_summary(parsed, courses)

    raw_h = [l["text"] for l in (full_lines if strategy.startswith(("fallback", "rotate")) else header_lines)]
    raw_s = [] if (is_portrait or strategy.startswith(("fallback", "rotate"))) else [l["text"] for l in summary_lines]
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
        template_id=template_id,
        courses=courses,
        cross_validation=cv_res,
        llm_comparison=llm_comparison,
    )
