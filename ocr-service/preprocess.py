"""OCR 自适应图像预处理（纯 OpenCV/NumPy，离线零额外依赖）。

原则：只在检测到对应退化特征时触发，绝不对清晰电子截图做多余变形或二值化。
1. deskew_pil_image: 自动检测 0.8°~15° 微小倾斜并旋转拉平（Hough 直线中位数 + 离散度门控）。
2. enhance_bgr_for_ocr:
   - 局部去红章（保留红章下方黑/灰文字笔画，用 R 通道亮度替换高饱和红色像素）；
   - 暗光/低对比度自适应 CLAHE 增强（仅低对比或偏暗时触发）。
"""

from __future__ import annotations

import math

import cv2
import numpy as np
from PIL import Image


def deskew_pil_image(img: Image.Image) -> tuple[Image.Image, float]:
    """检测并矫正 0.8°~15° 倾斜；若图像端正或置信度不足则原样返回。

    返回: (矫正后的 PIL Image, 实际旋转角度(度)，0.0 表示未旋转)
    """
    rgb = img.convert("RGB")
    gray = cv2.cvtColor(np.array(rgb), cv2.COLOR_RGB2GRAY)
    h, w = gray.shape[:2]
    if h < 120 or w < 120:
        return img, 0.0

    # 缩小至长边 1000px 检测直线，兼顾速度与抗噪
    scale = min(1.0, 1000.0 / float(max(w, h)))
    small = cv2.resize(gray, (max(1, int(w * scale)), max(1, int(h * scale))), interpolation=cv2.INTER_AREA) if scale < 1.0 else gray
    edges = cv2.Canny(small, 50, 150, apertureSize=3)
    min_len = max(40, int(small.shape[1] * 0.15))
    lines = cv2.HoughLinesP(edges, 1, np.pi / 180.0, threshold=80, minLineLength=min_len, maxLineGap=15)
    if lines is None or len(lines) < 8:
        return img, 0.0

    angles: list[float] = []
    # OpenCV 4.x 返回 (N, 1, 4)，OpenCV 5.x 返回 (N, 4)，统一 reshape 兼容两代版本
    for x1, y1, x2, y2 in np.asarray(lines).reshape(-1, 4):
        dx = float(x2 - x1)
        dy = float(y2 - y1)
        if dx == 0.0:
            continue
        ang = math.degrees(math.atan2(dy, dx))
        if abs(ang) <= 15.0:
            angles.append(ang)

    # 门控：至少 8 条近水平线，且角度集中（IQR <= 3°），避免误旋转
    if len(angles) < 8:
        return img, 0.0
    arr = np.array(angles, dtype=np.float32)
    q25, q75 = np.percentile(arr, [25, 75])
    if float(q75 - q25) > 3.0:
        return img, 0.0

    median_angle = float(np.median(arr))
    if abs(median_angle) < 0.8:
        return img, 0.0

    bgr = np.array(rgb)[:, :, ::-1]
    cos_a = abs(math.cos(math.radians(median_angle)))
    sin_a = abs(math.sin(math.radians(median_angle)))
    new_w = int(h * sin_a + w * cos_a)
    new_h = int(h * cos_a + w * sin_a)
    mat = cv2.getRotationMatrix2D((w / 2.0, h / 2.0), median_angle, 1.0)
    mat[0, 2] += (new_w / 2.0) - (w / 2.0)
    mat[1, 2] += (new_h / 2.0) - (h / 2.0)
    rotated = cv2.warpAffine(
        bgr,
        mat,
        (new_w, new_h),
        flags=cv2.INTER_CUBIC,
        borderMode=cv2.BORDER_CONSTANT,
        borderValue=(255, 255, 255),
    )
    out_img = Image.fromarray(rotated[:, :, ::-1])
    return out_img, round(median_angle, 2)


def _remove_red_stamp(bgr: np.ndarray) -> tuple[np.ndarray, bool]:
    """仅当检测到明显红色印章时，用 R 通道亮度替换高饱和红像素，保留下方黑字。"""
    hsv = cv2.cvtColor(bgr, cv2.COLOR_BGR2HSV)
    h_ch, s_ch, v_ch = hsv[:, :, 0], hsv[:, :, 1], hsv[:, :, 2]
    b_ch = bgr[:, :, 0].astype(np.int16)
    g_ch = bgr[:, :, 1].astype(np.int16)
    r_ch = bgr[:, :, 2].astype(np.int16)

    red_hue = (h_ch <= 10) | (h_ch >= 165)
    red_dom = (r_ch - np.maximum(g_ch, b_ch)) >= 40
    mask = red_hue & (s_ch >= 70) & (v_ch >= 70) & red_dom

    if float(np.count_nonzero(mask)) / float(mask.size) < 0.0015:
        return bgr, False

    out = bgr.copy()
    r_vals = bgr[:, :, 2]
    # 半透明红章压白纸 -> R 值高(近白)；红章压黑字 -> R 值低(保留深灰黑笔画)
    out[mask, 0] = r_vals[mask]
    out[mask, 1] = r_vals[mask]
    out[mask, 2] = r_vals[mask]
    return out, True


def _apply_clahe_if_needed(bgr: np.ndarray) -> tuple[np.ndarray, bool]:
    """仅在整体偏暗或低对比度时启用温和 LAB CLAHE，不损伤清晰电子截图/白底扫描件。"""
    gray = cv2.cvtColor(bgr, cv2.COLOR_BGR2GRAY)
    # 使用 p1/p99 而非 p5/p95：白底表格文字占比低（往往 <5%），用 p5 会误判为低对比度
    p1, p50, p99 = np.percentile(gray, [1, 50, 99])
    if p50 >= 160.0 and (p99 - p1) >= 120.0:
        return bgr, False

    lab = cv2.cvtColor(bgr, cv2.COLOR_BGR2LAB)
    l_ch, a_ch, b_ch = cv2.split(lab)
    clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))
    l_enh = clahe.apply(l_ch)
    out = cv2.cvtColor(cv2.merge((l_enh, a_ch, b_ch)), cv2.COLOR_LAB2BGR)
    return out, True


def enhance_bgr_for_ocr(bgr: np.ndarray) -> tuple[np.ndarray, list[str]]:
    """对裁剪后的 OCR 输入图做自适应去红章与低对比度增强。"""
    applied: list[str] = []
    out, stamp_removed = _remove_red_stamp(bgr)
    if stamp_removed:
        applied.append("remove_red_stamp")
    out, clahe_applied = _apply_clahe_if_needed(out)
    if clahe_applied:
        applied.append("clahe")
    return out, applied
