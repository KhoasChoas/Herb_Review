from __future__ import annotations

import json
import logging
import threading
import time
import urllib.parse
from dataclasses import dataclass

import requests

from app.config import settings

logger = logging.getLogger(__name__)

_TOKEN_LOCK = threading.Lock()
_TOKEN_CACHE: tuple[str, float] | None = None
_TOKEN_SAFETY_SECONDS = 300

_OAUTH_URL = "https://aip.baidubce.com/oauth/2.0/token"


def normalize_image_base64(image_base64: str) -> str:
    """Strip data-URI prefix and whitespace; Baidu expects raw base64 without header."""
    s = (image_base64 or "").strip()
    if not s:
        return ""
    if s.startswith("data:") and "," in s:
        s = s.split(",", 1)[1].strip()
    return "".join(s.split())


@dataclass
class PlantCandidate:
    name: str
    score: float


@dataclass
class PlantRecognitionResult:
    candidates: list[PlantCandidate]
    raw: dict


def _baidu_error_code_ok(raw: dict) -> bool:
    """Baidu 成功时可能不含 error_code，或为 0 / \"0\"。"""
    ec = raw.get("error_code")
    if ec is None:
        return True
    try:
        return int(ec) == 0
    except (TypeError, ValueError):
        return str(ec).strip() in {"", "0"}


def _fetch_access_token() -> tuple[str, int]:
    api_key = (settings.baidu_ai_api_key or "").strip()
    secret_key = (settings.baidu_ai_secret_key or "").strip()
    if not api_key or not secret_key:
        raise RuntimeError("Baidu AI credentials missing: set BAIDU_AI_API_KEY and BAIDU_AI_SECRET_KEY in .env")

    # 与官方 Python 示例一致：POST，query 带 grant_type/client_id/client_secret，Body 为空字符串
    qs = urllib.parse.urlencode(
        {
            "grant_type": "client_credentials",
            "client_id": api_key,
            "client_secret": secret_key,
        },
    )
    url = f"{_OAUTH_URL}?{qs}"
    try:
        r = requests.post(
            url,
            data="",
            headers={
                "Content-Type": "application/json",
                "Accept": "application/json",
            },
            timeout=20,
        )
    except requests.RequestException as exc:
        logger.exception("Baidu OAuth request failed")
        raise RuntimeError(f"Baidu OAuth network error: {exc}") from exc

    try:
        payload = r.json()
    except json.JSONDecodeError as exc:
        snippet = (r.text or "")[:800]
        logger.error("Baidu OAuth non-JSON response status=%s body=%s", r.status_code, snippet)
        raise RuntimeError(f"Baidu OAuth invalid JSON (HTTP {r.status_code}): {snippet}") from exc

    if r.status_code != 200:
        logger.error("Baidu OAuth HTTP %s: %s", r.status_code, payload)
        raise RuntimeError(f"Baidu OAuth HTTP {r.status_code}: {payload}")

    if payload.get("error"):
        logger.error("Baidu OAuth error payload: %s", payload)
        raise RuntimeError(
            f"Baidu OAuth failed: {payload.get('error')}: {payload.get('error_description', payload)}",
        )

    token = str(payload.get("access_token") or "").strip()
    expires_in = int(payload.get("expires_in") or 0)
    if not token:
        logger.error("Baidu OAuth missing access_token: %s", payload)
        raise RuntimeError(f"Baidu token response missing access_token: {payload}")
    if expires_in <= 0:
        expires_in = 2592000
    return token, expires_in


def get_access_token() -> str:
    global _TOKEN_CACHE
    now = time.time()
    with _TOKEN_LOCK:
        if _TOKEN_CACHE is not None:
            tok, exp_at = _TOKEN_CACHE
            if now + _TOKEN_SAFETY_SECONDS < exp_at:
                return tok
        tok, expires_in = _fetch_access_token()
        _TOKEN_CACHE = (tok, now + max(300, expires_in))
        return tok


def invalidate_token_cache() -> None:
    """供诊断接口在换密钥后清空缓存。"""
    global _TOKEN_CACHE
    with _TOKEN_LOCK:
        _TOKEN_CACHE = None


def recognize_plant(image_base64: str, top_num: int = 5) -> PlantRecognitionResult:
    image_b64 = normalize_image_base64(image_base64)
    if len(image_b64) < 16:
        raise RuntimeError("image_base64 too short after normalization (need raw base64 or data-uri)")

    token = get_access_token()
    endpoint = settings.baidu_ai_plant_endpoint.strip()
    if not endpoint:
        raise RuntimeError("BAIDU_AI_PLANT_ENDPOINT is empty")

    url = f"{endpoint}?access_token={urllib.parse.quote(token)}"
    form = {
        "image": image_b64,
        "top_num": str(max(1, min(10, int(top_num)))),
        "baike_num": "0",
    }
    try:
        r = requests.post(
            url,
            data=form,
            headers={"Content-Type": "application/x-www-form-urlencoded; charset=UTF-8"},
            timeout=30,
        )
    except requests.RequestException as exc:
        logger.exception("Baidu plant request failed")
        raise RuntimeError(f"Baidu plant network error: {exc}") from exc

    try:
        raw = r.json()
    except json.JSONDecodeError as exc:
        snippet = (r.text or "")[:800]
        logger.error("Baidu plant non-JSON status=%s body=%s", r.status_code, snippet)
        raise RuntimeError(f"Baidu plant invalid JSON (HTTP {r.status_code}): {snippet}") from exc

    if r.status_code != 200:
        logger.error("Baidu plant HTTP %s: %s", r.status_code, raw)
        raise RuntimeError(f"Baidu plant HTTP {r.status_code}: {raw}")

    if not _baidu_error_code_ok(raw):
        logger.error("Baidu plant API error_code: %s", raw)
        raise RuntimeError(f"Baidu plant API error {raw.get('error_code')}: {raw.get('error_msg') or raw}")

    rows = raw.get("result") or []
    if not isinstance(rows, list):
        rows = []

    candidates: list[PlantCandidate] = []
    for row in rows:
        if not isinstance(row, dict):
            continue
        name = str(row.get("name") or "").strip()
        if not name:
            continue
        score = float(row.get("score") or 0.0)
        candidates.append(PlantCandidate(name=name, score=score))

    return PlantRecognitionResult(candidates=candidates, raw=raw)
