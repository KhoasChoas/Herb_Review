from __future__ import annotations

from fastapi import APIRouter, Depends
from sqlalchemy import text
from sqlalchemy.orm import Session

from app.config import settings
from app.database import engine, get_db

router = APIRouter()


@router.get("/diagnostics/integration", summary="自检：数据库与科主任视图是否可用")
def integration_check(db: Session = Depends(get_db)) -> dict:
    steps: list[dict[str, str | bool]] = []

    try:
        db.execute(text("SELECT 1"))
        url = str(engine.url)
        if "@" in url:
            url = url.split("@", 1)[-1]
        steps.append({"step": "database", "ok": True, "detail": url})
    except Exception as e:  # noqa: BLE001
        steps.append({"step": "database", "ok": False, "detail": str(e)})

    try:
        n = db.scalar(text("SELECT COUNT(*) FROM director_work_overview"))
        steps.append({"step": "view director_work_overview", "ok": True, "detail": f"rows={int(n or 0)}"})
    except Exception as e:  # noqa: BLE001
        steps.append({"step": "view director_work_overview", "ok": False, "detail": str(e)})

    return {"ok": all(bool(s.get("ok")) for s in steps), "steps": steps}


@router.get("/diagnostics/baidu-ai", summary="自检：百度 OAuth（不调用识图、不落库）")
def baidu_ai_check() -> dict:
    """用于排查 502：仅尝试获取 access_token；请在控制台核对 API Key / Secret Key（不是 AES 字段）。"""
    from app.services.baidu_plant import get_access_token, invalidate_token_cache

    ak = (settings.baidu_ai_api_key or "").strip()
    sk = (settings.baidu_ai_secret_key or "").strip()
    if not ak or not sk:
        return {
            "ok": False,
            "configured": False,
            "api_key_length": len(ak),
            "secret_key_length": len(sk),
            "hint": "在 .env 中设置 BAIDU_AI_API_KEY 与 BAIDU_AI_SECRET_KEY（控制台应用的 API Key / Secret Key）",
        }
    masked = f"{ak[:4]}…{ak[-4:]}" if len(ak) > 8 else "(hidden)"
    try:
        invalidate_token_cache()
        tok = get_access_token()
        return {
            "ok": True,
            "configured": True,
            "api_key_masked": masked,
            "api_key_length": len(ak),
            "secret_key_length": len(sk),
            "access_token_prefix": f"{tok[:8]}…" if len(tok) > 10 else "(short)",
        }
    except Exception as e:  # noqa: BLE001
        return {
            "ok": False,
            "configured": True,
            "api_key_masked": masked,
            "api_key_length": len(ak),
            "secret_key_length": len(sk),
            "error": str(e),
            "hint": "若 OAuth 失败，请核对控制台「应用」里的 API Key 与 Secret Key；AES 等字段通常不用于此 OAuth。",
        }
