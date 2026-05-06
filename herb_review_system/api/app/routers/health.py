from __future__ import annotations

from fastapi import APIRouter
from app.util_time import now_sqlite_text

router = APIRouter()


@router.get("/health", summary="Liveness")
def health() -> dict[str, str]:
    return {"status": "ok", "server_time": now_sqlite_text()}
