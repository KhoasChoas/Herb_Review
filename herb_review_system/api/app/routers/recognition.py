from __future__ import annotations

import json
import logging

from fastapi import APIRouter, HTTPException, status
from sqlalchemy import select

from app.config import settings
from app.deps import CurrentPharmacistId, DbSession
from app.models import ReviewSession, SessionStep
from app.schemas.recognition import (
    HerbRecognitionCandidate,
    HerbRecognitionRequest,
    HerbRecognitionResponse,
)
from app.services.baidu_plant import recognize_plant
from app.services.herb_alias import herb_names_equivalent, map_herb_name, parse_alias_map
from app.services.local_herb_model import recognize_local_herb
from app.services.step_image_store import save_step_image_from_base64
from app.util_time import now_sqlite_text

logger = logging.getLogger(__name__)

router = APIRouter()


@router.post("/herb", response_model=HerbRecognitionResponse)
def recognize_herb(
    db: DbSession,
    pharmacist_id: CurrentPharmacistId,
    body: HerbRecognitionRequest,
) -> HerbRecognitionResponse:
    session = db.scalar(select(ReviewSession).where(ReviewSession.id == body.session_id))
    if session is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Session not found")
    if session.created_by_pharmacist_id != pharmacist_id:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Cannot recognize for other pharmacist sessions")
    step = db.scalar(
        select(SessionStep).where(
            SessionStep.id == body.step_id,
            SessionStep.session_id == body.session_id,
        ),
    )
    if step is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Session step not found")

    local_path = settings.herb_local_model_path
    if local_path is not None:
        local_file = local_path.expanduser().resolve()
        if not local_file.is_file():
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail={
                    "error": "local_model_missing",
                    "message": f"HERB_LOCAL_MODEL_PATH set but file not found: {local_file}",
                },
            )
        use_local = True
    else:
        local_file = None
        use_local = False
    provider = "local_torch" if use_local else "baidu_plant"

    try:
        if use_local:
            result = recognize_local_herb(body.image_base64, top_num=5)
        else:
            result = recognize_plant(body.image_base64, top_num=5)
    except HTTPException:
        raise
    except RuntimeError as exc:
        msg = str(exc)
        logger.error("recognition/herb failed: %s", msg)
        detail: dict | str
        if use_local:
            detail = {"error": "local_recognition", "message": msg}
            raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail=detail) from exc
        if "credentials missing" in msg.lower():
            detail = {
                "error": "baidu_credentials_missing",
                "message": msg,
                "diagnostics_url": "/api/v1/diagnostics/baidu-ai",
            }
            raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail=detail) from exc
        detail = {
            "error": "baidu_recognition",
            "message": msg,
            "diagnostics_url": "/api/v1/diagnostics/baidu-ai",
            "hint": "浏览器打开 Swagger 查看本响应 detail；或用 curl 见下方说明。",
        }
        raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail=detail) from exc
    except Exception as exc:  # noqa: BLE001
        logger.exception("recognition/herb unexpected error")
        err = "local_recognition" if use_local else "baidu_recognition"
        detail: dict = {"error": err, "message": str(exc)}
        if not use_local:
            detail["diagnostics_url"] = "/api/v1/diagnostics/baidu-ai"
        raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail=detail) from exc

    aliases = parse_alias_map(settings.baidu_herb_alias_json)
    mapped_candidates: list[tuple[str, str, float]] = []
    for c in result.candidates:
        mapped_name = map_herb_name(c.name, aliases)
        if mapped_name is None:
            continue
        mapped_candidates.append((c.name, mapped_name, float(c.score)))

    top = mapped_candidates[0] if mapped_candidates else None
    original = top[0] if top else None
    mapped = top[1] if top else None
    confidence = top[2] if top else None
    expected = (body.expected_herb_name or "").strip()

    # 精度增强：若处方期望药名已出现在候选中，且分值与 Top1 足够接近，则优先期望药名。
    if expected and mapped_candidates:
        expected_hit = max(
            (x for x in mapped_candidates if herb_names_equivalent(x[1], expected)),
            key=lambda x: x[2],
            default=None,
        )
        top_score = mapped_candidates[0][2]
        if expected_hit is not None:
            delta = max(0.0, float(settings.recognition_expected_boost_delta or 0.18))
            if expected_hit[2] + delta >= top_score:
                original = expected_hit[0]
                mapped = expected_hit[1]
                confidence = expected_hit[2]

    thr = float(settings.recognition_needs_review_below_confidence)
    if not (0.0 < thr <= 1.0):
        thr = 0.8

    if mapped is None:
        match_status = "pending"
    elif expected and herb_names_equivalent(mapped, expected):
        match_status = "correct"
    elif confidence is not None and confidence < thr:
        match_status = "needs_review"
    elif expected and not herb_names_equivalent(mapped, expected):
        match_status = "incorrect"
    else:
        match_status = "pending"

    raw_str = json.dumps(result.raw, ensure_ascii=False)
    max_len = max(500, int(settings.recognition_raw_max_chars or 8000))
    if len(raw_str) > max_len:
        raw_str = raw_str[:max_len] + "...(truncated)"

    comment_bits = [f"{provider} auto"]
    if original and mapped and original != mapped:
        comment_bits.append(f"original={original}")
    stored_uri = save_step_image_from_base64(
        body.session_id,
        body.step_id,
        body.image_base64,
        previous_image_uri=step.image_uri,
    )
    if stored_uri:
        step.image_uri = stored_uri
    step.llm_recognized_name = mapped
    step.llm_confidence = confidence
    step.llm_raw_response = raw_str
    step.match_status = match_status
    step.reviewer_comment = ";".join(comment_bits)[:500]
    step.updated_at = now_sqlite_text()
    db.add(step)
    db.commit()
    db.refresh(step)

    return HerbRecognitionResponse(
        provider=provider,
        recognized_name=mapped,
        original_name=original,
        confidence=confidence,
        match_status=match_status,
        candidates=[
            HerbRecognitionCandidate(name=orig, mapped_name=mapped_name, score=score)
            for (orig, mapped_name, score) in mapped_candidates
        ],
        raw_response=result.raw,
    )
