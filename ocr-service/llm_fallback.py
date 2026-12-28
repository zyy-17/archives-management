"""DeepSeek API 可选兜底解析模块（仅在本地 RapidOCR 未提全关键字段时触发）。

说明：
- DeepSeek 官方 API (deepseek-chat) 为文本模型，仅接收已脱敏的 OCR 文本行（不发送原图）。
- 使用 Python 标准库 urllib.request，无需额外安装第三方依赖。
- API Key 读取优先级：环境变量 DEEPSEEK_API_KEY > ocr-service/config.local.json。
- 未配置 API Key 时自动跳过，不影响正常离线 OCR 主流程。
"""

from __future__ import annotations

import json
import os
import re
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

CONFIG_LOCAL_PATH = Path(__file__).resolve().parent / "config.local.json"
DEFAULT_BASE_URL = "https://api.deepseek.com"
DEFAULT_MODEL = "deepseek-flash"

ALLOWED_FIELDS = (
    "studentNo",
    "name",
    "gender",
    "college",
    "major",
    "className",
    "enrollmentDate",
    "duration",
    "totalCredits",
    "avgScore",
    "gpa",
    "cet4Score",
    "cet6Score",
    "peScore",
)

SYSTEM_PROMPT = """你是高校成绩单信息抽取助手。根据给定的 OCR 识别文本行，严格提取以下 JSON 字段：
{
  "studentNo": "学号（纯数字字符串）或 null",
  "name": "姓名 或 null",
  "gender": "男 或 女 或 null",
  "college": "学院名称 或 null",
  "major": "专业名称 或 null",
  "className": "班级名称 或 null",
  "enrollmentDate": "入学日期（YYYY-MM-DD）或 null",
  "duration": "学制（如 4年）或 null",
  "totalCredits": 数字或 null,
  "avgScore": 数字或 null,
  "gpa": 数字或 null,
  "cet4Score": 整数或 null,
  "cet6Score": 整数或 null,
  "peScore": 数字或 null
}
规则：
1. 只依据文本中明确出现的信息提取，绝不编造或猜测。
2. 找不到或不确定时返回 null。
3. 仅输出合法 JSON 对象，不要包含 Markdown 代码块或任何解释文字。"""


def load_llm_config() -> dict[str, Any]:
    file_cfg: dict[str, Any] = {}
    if CONFIG_LOCAL_PATH.exists():
        try:
            file_cfg = json.loads(CONFIG_LOCAL_PATH.read_text(encoding="utf-8"))
        except Exception:
            file_cfg = {}

    api_key = (os.environ.get("DEEPSEEK_API_KEY") or file_cfg.get("deepseekApiKey") or "").strip()
    base_url = (os.environ.get("DEEPSEEK_BASE_URL") or file_cfg.get("deepseekBaseUrl") or DEFAULT_BASE_URL).strip().rstrip("/")
    model = (os.environ.get("DEEPSEEK_MODEL") or file_cfg.get("deepseekModel") or DEFAULT_MODEL).strip()
    timeout = int(os.environ.get("DEEPSEEK_TIMEOUT") or file_cfg.get("timeoutSeconds") or 20)
    return {
        "enabled": bool(api_key),
        "apiKey": api_key,
        "baseUrl": base_url,
        "model": model,
        "timeout": timeout,
    }


def is_llm_enabled() -> bool:
    return bool(load_llm_config()["enabled"])


def _extract_json_object(text: str) -> dict[str, Any]:
    cleaned = text.strip()
    cleaned = re.sub(r"^```(?:json)?\s*", "", cleaned, flags=re.IGNORECASE)
    cleaned = re.sub(r"\s*```$", "", cleaned)
    try:
        obj = json.loads(cleaned)
        return obj if isinstance(obj, dict) else {}
    except json.JSONDecodeError:
        m = re.search(r"\{.*\}", cleaned, flags=re.DOTALL)
        if not m:
            return {}
        try:
            obj = json.loads(m.group(0))
            return obj if isinstance(obj, dict) else {}
        except json.JSONDecodeError:
            return {}


def parse_with_deepseek(ocr_lines: list[str]) -> tuple[dict[str, Any] | None, str | None]:
    """调用 DeepSeek API 对 OCR 文本行做兜底结构化解析。

    返回: (解析字段字典或 None, 错误或跳过原因或 None)
    """
    cfg = load_llm_config()
    if not cfg["enabled"]:
        return None, "未配置 DEEPSEEK_API_KEY"

    text_body = "\n".join(line.strip() for line in ocr_lines if line and line.strip())
    if len(text_body) < 5:
        return None, "OCR 文本过短，跳过大模型兜底"

    # 限制长度避免浪费 token
    text_body = text_body[:4000]
    url = f"{cfg['baseUrl']}/v1/chat/completions"
    payload = {
        "model": cfg["model"],
        "temperature": 0.0,
        "response_format": {"type": "json_object"},
        "messages": [
            {"role": "system", "content": SYSTEM_PROMPT},
            {"role": "user", "content": f"以下是 OCR 识别出的成绩单文本行：\n{text_body}"},
        ],
    }
    req = urllib.request.Request(
        url,
        data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            "Authorization": f"Bearer {cfg['apiKey']}",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=cfg["timeout"]) as resp:
            raw = resp.read().decode("utf-8")
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", errors="ignore")[:200]
        return None, f"DeepSeek API HTTP {exc.code}: {detail}"
    except Exception as exc:
        return None, f"DeepSeek API 调用失败: {exc}"

    try:
        data = json.loads(raw)
        content = data["choices"][0]["message"]["content"]
    except Exception as exc:
        return None, f"DeepSeek 响应格式异常: {exc}"

    parsed_raw = _extract_json_object(content)
    if not parsed_raw:
        return None, "DeepSeek 未返回有效 JSON"

    sanitized: dict[str, Any] = {}
    for k in ALLOWED_FIELDS:
        v = parsed_raw.get(k)
        if v is None or v == "" or str(v).lower() == "null":
            continue
        sanitized[k] = v
    return sanitized, None
