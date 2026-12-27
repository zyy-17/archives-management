"""本地离线 RapidOCR FastAPI 服务（仅监听 127.0.0.1:8009）。"""

from __future__ import annotations

import io
import threading
from typing import Any

import fitz  # PyMuPDF
from fastapi import FastAPI, File, HTTPException, UploadFile
from PIL import Image
from rapidocr_onnxruntime import RapidOCR

from parser import parse_transcript_image, parse_transcript_pdf_bytes

app = FastAPI(title="Archives Local RapidOCR Service", version="1.0.0")

_ocr_lock = threading.Lock()
_ocr_engine: RapidOCR | None = None


def _get_engine() -> RapidOCR:
    global _ocr_engine
    if _ocr_engine is None:
        with _ocr_lock:
            if _ocr_engine is None:
                _ocr_engine = RapidOCR(intra_op_num_threads=2)
    return _ocr_engine


def _load_image_from_bytes(data: bytes, filename: str) -> Image.Image:
    lower = filename.lower()
    if lower.endswith(".pdf") or data[:5] == b"%PDF-":
        doc = fitz.open(stream=data, filetype="pdf")
        if doc.page_count == 0:
            raise ValueError("PDF 文件为空")
        page = doc[0]
        # 260 DPI 渲染（仅无文本层扫描 PDF 回退时使用），兼顾小字清晰度与 CPU 速度
        pix = page.get_pixmap(dpi=260, alpha=False)
        img = Image.frombytes("RGB", [pix.width, pix.height], pix.samples)
        doc.close()
        return img
    return Image.open(io.BytesIO(data))


@app.get("/health")
def health() -> dict[str, Any]:
    engine_ready = _ocr_engine is not None
    return {"status": "ok", "engineReady": engine_ready}


@app.post("/ocr/transcript")
def ocr_transcript(file: UploadFile = File(...)) -> dict[str, Any]:
    filename = file.filename or "upload.jpg"
    data = file.file.read()
    if not data:
        raise HTTPException(status_code=400, detail="上传文件为空")

    is_pdf = filename.lower().endswith(".pdf") or data[:5] == b"%PDF-"
    if is_pdf:
        try:
            native_res = parse_transcript_pdf_bytes(data)
            if native_res is not None:
                native_res["filename"] = filename
                return native_res
        except Exception:
            # 原生文本/表格直抽异常时平滑回退到图像渲染 + OCR
            pass

    try:
        img = _load_image_from_bytes(data, filename)
    except Exception as exc:
        raise HTTPException(status_code=400, detail=f"无法解析图像/PDF: {exc}") from exc

    engine = _get_engine()
    try:
        with _ocr_lock:
            result = parse_transcript_image(engine, img)
    except Exception as exc:
        raise HTTPException(status_code=500, detail=f"OCR 识别内部异常: {exc}") from exc
    result["filename"] = filename
    return result


if __name__ == "__main__":
    import uvicorn

    # 启动时预热模型，避免首次请求冷启动延迟
    _get_engine()
    uvicorn.run(app, host="127.0.0.1", port=8009, workers=1)
