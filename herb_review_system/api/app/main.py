from __future__ import annotations

import logging
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from starlette.staticfiles import StaticFiles

from app.config import settings
from app.routers import build_api_v1_router
from app.services.step_image_store import WEB_PREFIX

logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    """Preload local PyTorch model so first /recognition/herb does not block past client read timeouts."""
    p = settings.herb_local_model_path
    if p is not None:
        rp = Path(p).expanduser().resolve()
        if rp.is_file():
            logger.info("Startup: preloading local herb model from %s", rp)
            try:
                from app.services.local_herb_model import warmup_local_model_at_startup

                warmup_local_model_at_startup()
            except Exception:
                logger.exception(
                    "Startup: local herb model preload failed; recognition may timeout on first call",
                )
        else:
            logger.warning("Startup: HERB_LOCAL_MODEL_PATH set but file missing: %s", rp)
    yield
    try:
        from app.services.local_herb_model import invalidate_local_model_cache

        invalidate_local_model_cache()
    except Exception:
        logger.exception("Shutdown: failed to release local herb model")


app = FastAPI(
    title="Herb Review API",
    version="1.0.0",
    root_path=settings.api_root_path or "",
    lifespan=lifespan,
)

if settings.cors_origin_list == ["*"]:
    app.add_middleware(
        CORSMiddleware,
        allow_origins=["*"],
        allow_credentials=False,
        allow_methods=["*"],
        allow_headers=["*"],
    )
else:
    app.add_middleware(
        CORSMiddleware,
        allow_origins=settings.cors_origin_list,
        allow_credentials=True,
        allow_methods=["*"],
        allow_headers=["*"],
    )

app.include_router(build_api_v1_router(), prefix=settings.api_v1_prefix)

# 识图本地落盘：与 step_image_store.WEB_PREFIX 一致（默认 /static/herb-step-images）
_step_img_dir = settings.herb_step_image_storage_dir
_step_img_dir.mkdir(parents=True, exist_ok=True)
app.mount(WEB_PREFIX, StaticFiles(directory=str(_step_img_dir)), name="herb_step_images")


@app.get("/health", tags=["health"])
def root_health() -> dict[str, str]:
    return {"status": "ok"}
