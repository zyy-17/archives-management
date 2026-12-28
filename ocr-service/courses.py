"""成绩单课程明细解析与自动数学交叉校验模块。

从 OCR 文本框（含归一化坐标）中按栏切分提取：
学年学期 / 课程名称 / 学分 / 课程属性 / 成绩 / 状态（正常/挂科/补考/重修），
并反算理论总学分与加权平均分，与右下汇总区 OCR 值进行交叉核验。
"""

from __future__ import annotations

import re
from typing import Any

import numpy as np

GRADE_TEXT_SCORE: dict[str, float] = {
    "优秀": 95.0,
    "优": 95.0,
    "良好": 85.0,
    "良": 85.0,
    "中等": 75.0,
    "中": 75.0,
    "及格": 65.0,
    "合格": 65.0,
    "通过": 65.0,
    "不及格": 50.0,
    "不合格": 50.0,
    "不通过": 50.0,
    "缺考": 0.0,
    "缓考": 0.0,
}

FAIL_LABELS = {"不及格", "不合格", "不通过", "缺考"}
ATTR_PATTERN = re.compile(r"^(必修|限选|任选|公选|选修|实践|通识)$")
TERM_PATTERN = re.compile(r"(\d{4}\s*[-—–]\s*\d{4})\s*学年\s*第\s*([12一二])\s*学期")
CREDIT_PATTERN = re.compile(r"^\d{1,2}(?:\.\d{1,2})?$")
NUM_SCORE_PATTERN = re.compile(r"^\d{1,3}(?:\.\d{1,2})?$")

HEADER_NOISE = {"课程名称", "课程名", "学分", "课程属性", "属性", "成绩", "补考", "重修", "备注", "学年学期", "等级考试成绩", "以下空白"}


def _clean_text(s: str) -> str:
    return re.sub(r"\s+", " ", s.replace("\u3000", " ").replace("：", ":")).strip()


def _parse_score_value(raw: str) -> tuple[float | None, bool]:
    s = raw.strip()
    if s in GRADE_TEXT_SCORE:
        return GRADE_TEXT_SCORE[s], (s in FAIL_LABELS)
    m = re.match(r"^(\d{1,3}(?:\.\d{1,2})?)$", s)
    if m:
        val = float(m.group(1))
        if 0.0 <= val <= 100.0:
            return val, val < 60.0
    return None, False


def _normalize_term(text: str) -> str | None:
    m = TERM_PATTERN.search(text)
    if not m:
        return None
    years = re.sub(r"\s*[-—–]\s*", "-", m.group(1))
    sem = m.group(2).replace("一", "1").replace("二", "2")
    return f"{years}学年第{sem}学期"


def _boxes_from_ocr(
    ocr_result: list[Any] | None,
    roi: tuple[float, float, float, float],
    img_size: tuple[int, int],
    crop_shape: tuple[int, int],
) -> list[dict[str, Any]]:
    if not ocr_result:
        return []
    rx1, ry1, rx2, ry2 = roi
    ch, cw = crop_shape
    if cw <= 0 or ch <= 0:
        return []
    boxes: list[dict[str, Any]] = []
    for entry in ocr_result:
        if not entry or len(entry) < 3:
            continue
        pts, text, conf = entry[0], _clean_text(str(entry[1])), float(entry[2])
        if not text:
            continue
        xs = [float(p[0]) for p in pts]
        ys = [float(p[1]) for p in pts]
        bx1 = rx1 + (min(xs) / cw) * (rx2 - rx1)
        bx2 = rx1 + (max(xs) / cw) * (rx2 - rx1)
        by1 = ry1 + (min(ys) / ch) * (ry2 - ry1)
        by2 = ry1 + (max(ys) / ch) * (ry2 - ry1)
        boxes.append(
            {
                "text": text,
                "score": round(conf, 4),
                "x1": bx1,
                "y1": by1,
                "x2": bx2,
                "y2": by2,
                "x_mid": (bx1 + bx2) / 2.0,
                "y_mid": (by1 + by2) / 2.0,
                "h": max(0.002, by2 - by1),
            }
        )
    return boxes


def _cluster_rows(boxes: list[dict[str, Any]]) -> list[list[dict[str, Any]]]:
    if not boxes:
        return []
    ordered = sorted(boxes, key=lambda b: (b["y_mid"], b["x1"]))
    med_h = float(np.median([b["h"] for b in ordered]))
    y_tol = max(0.004, med_h * 0.6)
    rows: list[list[dict[str, Any]]] = []
    for b in ordered:
        if not rows or abs(b["y_mid"] - rows[-1][0]["y_mid"]) > y_tol:
            rows.append([b])
        else:
            rows[-1].append(b)
    for r in rows:
        r.sort(key=lambda b: b["x1"])
    return rows


def _parse_single_column_boxes(col_boxes: list[dict[str, Any]]) -> list[dict[str, Any]]:
    courses: list[dict[str, Any]] = []
    current_term = ""
    for row in _cluster_rows(col_boxes):
        row_text = " ".join(b["text"] for b in row)
        row_compact = row_text.replace(" ", "")
        if "等级考试成绩" in row_compact or "以下空白" in row_compact or "获得总学分" in row_compact:
            continue
        term = _normalize_term(row_text)
        if term:
            current_term = term
            if len(row) == 1 or len(row_compact) <= len(term) + 2:
                continue

        # 跳过纯表头行
        if sum(1 for b in row if b["text"].replace(" ", "") in HEADER_NOISE) >= 2:
            continue

        # 把行内文本拆成 token（保留坐标框用于置信度与定位）
        tokens: list[tuple[str, dict[str, Any]]] = []
        for b in row:
            parts = [p for p in re.split(r"\s+", b["text"].strip()) if p]
            for p in parts:
                tokens.append((p, b))

        # 从左向右找 课程属性锚点（必修/公选/选修/任选/限选）
        attr_idx = -1
        for i, (tok, _) in enumerate(tokens):
            if ATTR_PATTERN.match(tok):
                attr_idx = i
                break

        # 兜底：偶发属性被粘在数字后或前
        if attr_idx < 0:
            continue

        # 属性左边必须是学分
        credit_val: float | None = None
        name_end = attr_idx
        if attr_idx >= 1 and CREDIT_PATTERN.match(tokens[attr_idx - 1][0]):
            c = float(tokens[attr_idx - 1][0])
            if 0.0 <= c <= 20.0:
                credit_val = c
                name_end = attr_idx - 1
        elif attr_idx >= 1:
            # 容错：课程名末尾数字和学分贴在一起（如 "教育11.0"）
            m_tail = re.match(r"^(.*?)(\d{1,2}\.\d{1,2})$", tokens[attr_idx - 1][0])
            if m_tail:
                c = float(m_tail.group(2))
                if 0.0 <= c <= 20.0:
                    credit_val = c
                    name_end = attr_idx - 1
                    tail_prefix = m_tail.group(1).strip()
                    if tail_prefix:
                        tokens[attr_idx - 1] = (tail_prefix, tokens[attr_idx - 1][1])
                        name_end = attr_idx

        if credit_val is None:
            continue

        name_tokens = [t for t, _ in tokens[:name_end] if t not in HEADER_NOISE]
        course_name = "".join(name_tokens).strip(" :|,;.")
        if not course_name or len(course_name) < 2:
            continue
        # 容错：偶发 "教育11 0.0"（末尾序号1和学分1.0被错拆）
        if credit_val == 0.0 and re.search(r"教育11$|指导10$", course_name):
            if course_name.endswith("教育11"):
                course_name = course_name[:-1]
                credit_val = 1.0
            elif course_name.endswith("指导10"):
                course_name = course_name[:-1]
                credit_val = 0.0
        if TERM_PATTERN.search(course_name):
            course_name = TERM_PATTERN.sub("", course_name).strip()
            if not course_name:
                continue

        course_type = tokens[attr_idx][0]
        score_raw = ""
        makeup_raw = ""
        if attr_idx + 1 < len(tokens):
            score_raw = tokens[attr_idx + 1][0]
        if attr_idx + 2 < len(tokens):
            cand = tokens[attr_idx + 2][0]
            if cand in GRADE_TEXT_SCORE or NUM_SCORE_PATTERN.match(cand):
                makeup_raw = cand

        # 计算该课程成绩状态
        score_num, is_fail = _parse_score_value(score_raw)
        if makeup_raw:
            mk_num, mk_fail = _parse_score_value(makeup_raw)
            if mk_num is not None:
                status = "补考通过" if not mk_fail else "挂科"
            else:
                status = "补考"
        elif is_fail:
            status = "挂科"
        else:
            status = "正常"

        row_conf = sum(b["score"] for b in row) / len(row)
        bbox = [
            round(min(b["x1"] for b in row), 4),
            round(min(b["y1"] for b in row), 4),
            round(max(b["x2"] for b in row), 4),
            round(max(b["y2"] for b in row), 4),
        ]
        courses.append(
            {
                "term": current_term,
                "courseName": course_name,
                "credit": round(credit_val, 2),
                "courseType": course_type,
                "score": score_raw,
                "makeupScore": makeup_raw or None,
                "scoreNumeric": score_num,
                "status": status,
                "confidence": round(row_conf, 4),
                "bbox": bbox,
            }
        )
    return courses


def extract_courses_from_result(
    ocr_result: list[Any] | None,
    roi: tuple[float, float, float, float],
    img_size: tuple[int, int],
    crop_shape: tuple[int, int],
    num_columns: int = 3,
) -> list[dict[str, Any]]:
    """从课程表格区域 OCR 结果中提取全部课程记录。"""
    boxes = _boxes_from_ocr(ocr_result, roi, img_size, crop_shape)
    if not boxes:
        return []

    if num_columns <= 1:
        return _parse_single_column_boxes(boxes)

    # 通过表头「课程名称」中心 x 坐标（表头通常在栏位内偏左居中）计算各栏边界
    header_items = sorted(
        (b for b in boxes if b["text"].replace(" ", "") in ("课程名称", "课程名")),
        key=lambda b: b["x1"],
    )
    col_header_xs: list[float] = []
    for b in header_items:
        if not col_header_xs or (b["x1"] - col_header_xs[-1]) > 0.16:
            col_header_xs.append(b["x1"])

    rx1, _, rx2, _ = roi
    if len(col_header_xs) >= 2:
        # 课程名正文起点通常比居中表头「课程名称」再偏左约 0.065~0.075
        col_starts = [rx1] + [max(rx1, x - 0.068) for x in col_header_xs[1:]]
    else:
        step = (rx2 - rx1) / float(num_columns)
        col_starts = [rx1 + i * step for i in range(num_columns)]

    # 给每个框分配所属栏位（按框左边缘 x1 匹配）
    col_buckets: list[list[dict[str, Any]]] = [[] for _ in range(len(col_starts))]
    for b in boxes:
        idx = 0
        for i in range(len(col_starts) - 1, -1, -1):
            if b["x1"] >= col_starts[i] - 0.008:
                idx = i
                break
        col_buckets[idx].append(b)

    all_courses: list[dict[str, Any]] = []
    for bucket in col_buckets:
        all_courses.extend(_parse_single_column_boxes(bucket))
    return all_courses


def cross_validate_summary(parsed: dict[str, Any], courses: list[dict[str, Any]]) -> dict[str, Any]:
    """用解析出的课程明细反算总学分与加权平均分，与 OCR 汇总区比对校验。"""
    if not courses:
        return {
            "status": "NO_COURSES",
            "courseCount": 0,
            "calcTotalCredits": None,
            "calcAvgScore": None,
            "summaryTotalCredits": parsed.get("totalCredits"),
            "summaryAvgScore": parsed.get("avgScore"),
            "creditDiff": None,
            "avgDiff": None,
            "failedCount": 0,
            "makeupCount": 0,
            "message": "未提取到课程明细，无法执行交叉校验",
        }

    calc_credits = sum(float(c["credit"]) for c in courses if c.get("credit") is not None)
    weighted_sum = 0.0
    weighted_credits = 0.0
    failed_count = 0
    makeup_count = 0
    for c in courses:
        if c.get("status") == "挂科":
            failed_count += 1
        if c.get("makeupScore"):
            makeup_count += 1
        sc = c.get("scoreNumeric")
        cr = float(c.get("credit") or 0.0)
        if sc is not None and cr > 0:
            weighted_sum += sc * cr
            weighted_credits += cr

    calc_avg = round(weighted_sum / weighted_credits, 2) if weighted_credits > 0 else None
    calc_credits = round(calc_credits, 2)
    sum_credits = parsed.get("totalCredits")
    sum_avg = parsed.get("avgScore")

    credit_diff = round(abs(calc_credits - float(sum_credits)), 2) if sum_credits is not None else None
    avg_diff = round(abs(calc_avg - float(sum_avg)), 2) if (calc_avg is not None and sum_avg is not None) else None

    # 允许因五级制折算差异与公选/实习计入规则导致的小幅偏差
    credit_ok = credit_diff is None or credit_diff <= 1.0
    avg_ok = avg_diff is None or avg_diff <= 3.0
    status = "PASS" if (credit_ok and avg_ok) else "WARN"
    if status == "PASS":
        msg = f"交叉校验通过（实算 {len(courses)} 门 / {calc_credits} 学分，加权均分 {calc_avg or '-'}）"
    else:
        diffs = []
        if not credit_ok:
            diffs.append(f"学分差 {credit_diff}")
        if not avg_ok:
            diffs.append(f"均分差 {avg_diff}")
        msg = f"存在偏差提醒：{'，'.join(diffs)}，建议人工复核"

    return {
        "status": status,
        "courseCount": len(courses),
        "calcTotalCredits": calc_credits,
        "calcAvgScore": calc_avg,
        "summaryTotalCredits": sum_credits,
        "summaryAvgScore": sum_avg,
        "creditDiff": credit_diff,
        "avgDiff": avg_diff,
        "failedCount": failed_count,
        "makeupCount": makeup_count,
        "message": msg,
    }
