"""复核步骤识图本地落盘（与 DB `session_steps.image_uri` 配套）。

约定（默认，均在仓库 ``herb_review_system`` 之下，不高于你本机上的 Work 工程路径）：

- **物理目录**：``<herb_review_system>/data/herb_step_images/``，或由环境变量 ``HERB_STEP_IMAGE_DIR`` 指定为任意绝对路径。
- **文件名**：``{session_id}_{step_id}_{uuid}{suffix}``，suffix 由文件头魔数判定（.jpg / .png / .webp，未知则为 .bin）。
- **写入 DB 的 URI**：``/static/herb-step-images/<filename>``，与 ``main.py`` 中 StaticFiles 挂载路径一致；客户端用 ``API 根主机 + 该相对路径`` 拉取。

查询：仅通过会话/时间线接口返回的 ``image_uri``（或视图里的 ``step_image_uri``）即可；不在此模块另建索引文件。
"""

from __future__ import annotations

import base64
import logging
import uuid
from datetime import datetime
from pathlib import Path

from app.config import settings
from app.services.baidu_plant import normalize_image_base64

logger = logging.getLogger(__name__)

WEB_PREFIX = "/static/herb-step-images"
MAX_IMAGE_BYTES = 12 * 1024 * 1024


def _suffix_from_magic(header: bytes) -> str:
    if len(header) >= 3 and header[:3] == b"\xff\xd8\xff":
        return ".jpg"
    if len(header) >= 8 and header[:8] == b"\x89PNG\r\n\x1a\n":
        return ".png"
    if len(header) >= 12 and header[:4] == b"RIFF" and header[8:12] == b"WEBP":
        return ".webp"
    return ".bin"


def _date_folder_parts() -> tuple[str, str, str]:
    now = datetime.now()
    return (now.strftime("%Y"), now.strftime("%m"), now.strftime("%d"))


def _safe_session_id(session_id: str) -> str:
    return "".join(c if c.isalnum() or c in "-_" else "_" for c in session_id)[:64]


def _resolve_stored_path(image_uri: str | None) -> Path | None:
    if not image_uri or not image_uri.startswith(f"{WEB_PREFIX}/"):
        return None
    relative = image_uri.removeprefix(f"{WEB_PREFIX}/").strip("/")
    if not relative:
        return None
    path = (settings.herb_step_image_storage_dir / relative).resolve()
    base = settings.herb_step_image_storage_dir.resolve()
    try:
        path.relative_to(base)
    except ValueError:
        logger.warning("step_image_store: skip deleting path outside storage dir: %s", image_uri)
        return None
    return path


def delete_step_image(image_uri: str | None) -> None:
    path = _resolve_stored_path(image_uri)
    if path is None or not path.exists():
        return
    try:
        path.unlink()
        logger.info("step_image_store: deleted previous image %s", path)
    except OSError as exc:
        logger.warning("step_image_store: delete failed %s: %s", path, exc)


def save_step_image_from_base64(
    session_id: str,
    step_id: int,
    image_base64: str,
    *,
    previous_image_uri: str | None = None,
) -> str | None:
    """
    将识别请求中的图片写入本地目录，返回可写入 ``SessionStep.image_uri`` 的 **URL 路径片段**
    （形如 ``/static/herb-step-images/xxx.jpg``）。失败时返回 ``None`` 并打日志，不抛异常。
    """
    b64 = normalize_image_base64(image_base64)
    if len(b64) < 32:
        logger.warning("step_image_store: base64 too short, skip save (session=%s step=%s)", session_id, step_id)
        return None
    try:
        raw = base64.b64decode(b64, validate=False)
    except Exception as exc:  # noqa: BLE001
        logger.warning("step_image_store: base64 decode failed: %s", exc)
        return None
    if len(raw) > MAX_IMAGE_BYTES:
        logger.warning("step_image_store: image too large (%s bytes), skip", len(raw))
        return None
    if len(raw) < 32:
        logger.warning("step_image_store: decoded payload too small, skip")
        return None

    dest_dir: Path = settings.herb_step_image_storage_dir.joinpath(*_date_folder_parts())
    try:
        dest_dir.mkdir(parents=True, exist_ok=True)
    except OSError as exc:
        logger.error("step_image_store: cannot create directory %s: %s", dest_dir, exc)
        return None

    suffix = _suffix_from_magic(raw[:32])
    safe_sid = _safe_session_id(session_id)
    name = f"{safe_sid}_{step_id}_{uuid.uuid4().hex}{suffix}"
    path = dest_dir / name
    try:
        path.write_bytes(raw)
    except OSError as exc:
        logger.error("step_image_store: write failed %s: %s", path, exc)
        return None

    relative = path.relative_to(settings.herb_step_image_storage_dir).as_posix()
    uri = f"{WEB_PREFIX}/{relative}"
    if previous_image_uri and previous_image_uri != uri:
        delete_step_image(previous_image_uri)
    logger.info("step_image_store: saved %s bytes -> %s (uri=%s)", len(raw), path, uri)
    return uri
