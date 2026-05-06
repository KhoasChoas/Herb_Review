from __future__ import annotations

import re
from typing import Any

from fastapi import APIRouter, HTTPException, Query, status
from sqlalchemy import select, text
from sqlalchemy.orm import selectinload

from app.deps import CurrentPharmacist, CurrentPharmacistId, DbSession
from app.models import ReviewSession, SessionStep
from app.schemas.review_session import (
    ErrorReportCreated,
    ReviewSessionCreate,
    ReviewSessionOut,
    SessionStatusPatch,
    SessionStepErrorReportCreate,
    SessionStepOut,
    SessionStepPatch,
)
from app.services.review_sessions import create_session_with_specific_steps, create_session_with_steps
from app.util_time import now_sqlite_text

router = APIRouter()
_PARENT_SESSION_RE = re.compile(r"(?:^|[;,\s])parent_session_id=([^;,\s]+)")
_SOURCE_STEP_RE = re.compile(r"来源步骤\s*(\d+)")


def _inbox_extra_by_step_id(db: DbSession, session_id: str) -> dict[int, dict[str, Any]]:
    """Per session_step.id: awaiting inbox, or resolved error_report_reviews row."""
    pending_rows = db.execute(
        text(
            """
            SELECT er.step_id AS step_id
            FROM error_reports er
            WHERE er.session_id = :sid AND er.status IN ('open', 'notified')
            """,
        ),
        {"sid": session_id},
    ).fetchall()
    pending_step_ids = {int(r._mapping["step_id"]) for r in pending_rows}

    rev_rows = db.execute(
        text(
            """
            SELECT er.step_id AS step_id, rv.id AS review_id, rv.decision AS decision,
                   rv.agreed_herb_name AS agreed, rv.comment AS comment,
                   p.full_name AS reviewer_name
            FROM error_reports er
            JOIN error_report_reviews rv ON rv.error_report_id = er.id
            JOIN pharmacists p ON p.id = rv.reviewer_pharmacist_id
            WHERE er.session_id = :sid
            """,
        ),
        {"sid": session_id},
    ).fetchall()
    best: dict[int, dict[str, Any]] = {}
    for r in rev_rows:
        sid = int(r._mapping["step_id"])
        rid = int(r._mapping["review_id"])
        cur = best.get(sid)
        if cur is None or rid > cur["review_id"]:
            best[sid] = {
                "review_id": rid,
                "decision": str(r._mapping["decision"]),
                "agreed": r._mapping["agreed"],
                "comment": r._mapping["comment"],
                "reviewer_name": r._mapping["reviewer_name"],
            }

    out: dict[int, dict[str, Any]] = {}
    for step_id, rev in best.items():
        out[step_id] = {
            "error_inbox_awaiting": False,
            "error_inbox_decision": rev["decision"],
            "error_inbox_agreed_herb_name": rev["agreed"],
            "error_inbox_comment": rev["comment"],
            "error_inbox_reviewer_name": rev["reviewer_name"],
        }
    for step_id in pending_step_ids:
        if step_id not in out:
            out[step_id] = {
                "error_inbox_awaiting": True,
                "error_inbox_decision": None,
                "error_inbox_agreed_herb_name": None,
                "error_inbox_comment": None,
                "error_inbox_reviewer_name": None,
            }
    return out


def _enrich_review_session_steps(db: DbSession, out: ReviewSessionOut) -> ReviewSessionOut:
    extra = _inbox_extra_by_step_id(db, out.id)
    if not extra:
        return out
    new_steps: list[SessionStepOut] = []
    for st in out.steps:
        ex = extra.get(st.id)
        if ex:
            new_steps.append(st.model_copy(update=ex))
        else:
            new_steps.append(st)
    return out.model_copy(update={"steps": new_steps})


def _parent_session_id(notes: str | None) -> str | None:
    if not notes:
        return None
    m = _PARENT_SESSION_RE.search(notes)
    return m.group(1).strip() if m else None


def _source_step_index(step: SessionStep) -> int:
    comment = step.reviewer_comment or ""
    m = _SOURCE_STEP_RE.search(comment)
    if m:
        return int(m.group(1))
    return int(step.step_index)


def _load_session_chain(db: DbSession, session: ReviewSession) -> list[ReviewSession]:
    sessions = db.scalars(
        select(ReviewSession)
        .where(ReviewSession.prescription_id == session.prescription_id)
        .options(
            selectinload(ReviewSession.steps),
            selectinload(ReviewSession.prescription),
        ),
    ).all()
    by_id = {str(s.id): s for s in sessions}
    child_map: dict[str, list[ReviewSession]] = {}
    for s in sessions:
        parent_id = _parent_session_id(s.notes)
        if not parent_id:
            continue
        child_map.setdefault(parent_id, []).append(s)
    for sid in child_map:
        child_map[sid].sort(key=lambda x: (x.created_at, x.id))

    current = session
    seen: set[str] = set()
    while True:
        parent_id = _parent_session_id(current.notes)
        if not parent_id or parent_id in seen:
            break
        parent = by_id.get(parent_id)
        if parent is None:
            break
        seen.add(parent_id)
        current = parent
    chain = [current]
    seen = {str(current.id)}
    while True:
        children = [x for x in child_map.get(str(current.id), []) if str(x.id) not in seen]
        if not children:
            break
        current = children[-1]
        chain.append(current)
        seen.add(str(current.id))
    return chain


def _merge_session_chain(db: DbSession, chain: list[ReviewSession], fallback: ReviewSessionOut) -> ReviewSessionOut:
    if len(chain) <= 1:
        return _enrich_review_session_steps(db, fallback)
    root = chain[0]
    root_index_by_item_id: dict[int, int] = {}
    for st in sorted(root.steps, key=lambda x: x.step_index):
        if st.prescription_item_id is not None:
            root_index_by_item_id[int(st.prescription_item_id)] = int(st.step_index)

    merged_steps: dict[tuple[str, int], tuple[int, SessionStepOut]] = {}
    for s in chain:
        extras = _inbox_extra_by_step_id(db, s.id)
        for step in sorted(s.steps, key=lambda x: x.step_index):
            step_out = SessionStepOut.model_validate(step)
            ex = extras.get(step.id)
            if ex:
                step_out = step_out.model_copy(update=ex)
            parsed_idx = _source_step_index(step)
            if step.prescription_item_id is not None:
                item_id = int(step.prescription_item_id)
                display_idx = root_index_by_item_id.get(item_id, parsed_idx)
                merge_key = ("item", item_id)
            else:
                display_idx = parsed_idx
                merge_key = ("idx", parsed_idx)
            merged_steps[merge_key] = (
                display_idx,
                step_out.model_copy(update={"step_index": display_idx}),
            )

    ordered_steps = [
        x[1]
        for x in sorted(
            merged_steps.values(),
            key=lambda pair: pair[0],
        )
    ]
    return fallback.model_copy(update={"steps": ordered_steps})


def _build_review_session_out(db: DbSession, session: ReviewSession) -> ReviewSessionOut:
    out = ReviewSessionOut.model_validate(session)
    # 返工中的会话需要保持“当前会话 step.id 可写”，否则前端 PATCH 会打到父会话 step_id 导致 404。
    # 仅在已完成会话（含完整历史查看）场景下做链路合并展示。
    if _parent_session_id(session.notes) and session.status != "completed":
        return _enrich_review_session_steps(db, out)
    chain = _load_session_chain(db, session)
    return _merge_session_chain(db, chain, out)


def _find_step_in_session_chain(db: DbSession, session_id: str, step_id: int) -> SessionStep | None:
    session = db.scalar(
        select(ReviewSession)
        .where(ReviewSession.id == session_id)
        .options(
            selectinload(ReviewSession.steps),
            selectinload(ReviewSession.prescription),
        ),
    )
    if session is None:
        return None
    for s in _load_session_chain(db, session):
        for st in s.steps:
            if int(st.id) == int(step_id):
                return st
    return None


def _merge_review_session_notes(existing: str | None, fragment: str | None) -> str | None:
    frag = (fragment or "").strip()
    if not frag:
        return existing
    cur = (existing or "").strip()
    if frag in cur:
        return existing if cur else None
    return f"{cur};{frag}" if cur else frag


def _append_audit_log(
    db: DbSession,
    *,
    action: str,
    session_id: str,
    pharmacist_id: int,
    detail: str,
) -> None:
    now = now_sqlite_text()
    db.execute(
        text(
            """
            CREATE TABLE IF NOT EXISTS review_audit_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                action TEXT NOT NULL,
                session_id TEXT NOT NULL,
                pharmacist_id INTEGER NOT NULL,
                detail TEXT,
                created_at TEXT NOT NULL
            )
            """
        ),
    )
    db.execute(
        text(
            """
            INSERT INTO review_audit_logs (action, session_id, pharmacist_id, detail, created_at)
            VALUES (:action, :sid, :pid, :detail, :now)
            """
        ),
        {
            "action": action,
            "sid": session_id,
            "pid": pharmacist_id,
            "detail": detail,
            "now": now,
        },
    )


@router.post("", response_model=ReviewSessionOut)
def create_review_session(
    db: DbSession,
    pharmacist_id: CurrentPharmacistId,
    body: ReviewSessionCreate,
) -> ReviewSessionOut:
    try:
        session = create_session_with_steps(
            db,
            prescription_id=body.prescription_id,
            pharmacist_id=pharmacist_id,
            status=body.status,
            llm_model_name=body.llm_model_name,
            notes=body.notes,
        )
    except ValueError as e:
        if str(e) == "prescription_not_found":
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Prescription not found") from e
        raise

    return _build_review_session_out(db, session)


@router.get("/{session_id}", response_model=ReviewSessionOut)
def get_review_session(db: DbSession, session_id: str) -> ReviewSessionOut:
    s = db.scalar(
        select(ReviewSession)
        .where(ReviewSession.id == session_id)
        .options(
            selectinload(ReviewSession.steps),
            selectinload(ReviewSession.prescription),
        ),
    )
    if s is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Session not found")
    return _build_review_session_out(db, s)


@router.get("", response_model=list[ReviewSessionOut])
def list_review_sessions(
    db: DbSession,
    pharmacist_id: CurrentPharmacistId,
    prescription_id: int | None = Query(default=None),
    mine: bool = Query(
        default=False,
        description="If true, only sessions created by the authenticated pharmacist.",
    ),
    limit: int = Query(default=50, ge=1, le=200),
) -> list[ReviewSessionOut]:
    stmt = (
        select(ReviewSession)
        .options(
            selectinload(ReviewSession.steps),
            selectinload(ReviewSession.prescription),
        )
        .order_by(ReviewSession.created_at.desc())
    )
    if prescription_id is not None:
        stmt = stmt.where(ReviewSession.prescription_id == prescription_id)
    if mine:
        stmt = stmt.where(ReviewSession.created_by_pharmacist_id == pharmacist_id)
    rows = db.scalars(stmt.limit(limit)).all()
    return [_build_review_session_out(db, r) for r in rows]


@router.patch("/{session_id}/steps/{step_id}", response_model=SessionStepOut)
def patch_session_step(
    db: DbSession,
    pharmacist_id: CurrentPharmacistId,
    session_id: str,
    step_id: int,
    body: SessionStepPatch,
) -> SessionStepOut:
    step = db.scalar(
        select(SessionStep).where(SessionStep.id == step_id, SessionStep.session_id == session_id),
    )
    if step is None:
        step = _find_step_in_session_chain(db, session_id, step_id)
    if step is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Step not found for this session chain")

    data = body.model_dump(exclude_unset=True)
    now = now_sqlite_text()
    for k, v in data.items():
        setattr(step, k, v)
    step.updated_at = now
    comment_text = (getattr(step, "reviewer_comment", None) or "").lower()
    if any(tag in comment_text for tag in ("manual_fix", "inbox_adjust", "adjust")):
        _append_audit_log(
            db,
            action="review_step_manual_fix",
            session_id=str(step.session_id),
            pharmacist_id=pharmacist_id,
            detail=f"step_id={step.id};comment={step.reviewer_comment or ''}",
        )

    db.add(step)
    db.commit()
    db.refresh(step)
    out_step = SessionStepOut.model_validate(step)
    ex = _inbox_extra_by_step_id(db, session_id).get(step_id)
    if ex:
        out_step = out_step.model_copy(update=ex)
    return out_step


@router.post("/{session_id}/steps/{step_id}/error-report", response_model=ErrorReportCreated)
def report_session_step_error(
    db: DbSession,
    pharmacist: CurrentPharmacist,
    session_id: str,
    step_id: int,
    body: SessionStepErrorReportCreate,
) -> ErrorReportCreated:
    """Create an error_reports row for this session step (broadcast / inbox workflow)."""
    if not pharmacist.can_submit_error_report:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="This pharmacist account is not allowed to submit error reports",
        )
    step = db.scalar(
        select(SessionStep).where(SessionStep.id == step_id, SessionStep.session_id == session_id),
    )
    if step is None:
        step = _find_step_in_session_chain(db, session_id, step_id)
    if step is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Step not found for this session chain")

    dup = db.execute(
        text(
            "SELECT id FROM error_reports WHERE step_id = :sid AND status IN ('open', 'notified') LIMIT 1",
        ),
        {"sid": step_id},
    ).first()
    if dup is not None:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail="An open error report already exists for this step",
        )

    now = now_sqlite_text()
    desc = (body.description or "").strip() or None
    db.execute(
        text(
            """
            INSERT INTO error_reports (
                session_id, step_id, reported_by_pharmacist_id, description, status, created_at
            ) VALUES (:rsid, :stid, :pid, :desc, 'open', :now)
            """
        ),
        {
            "rsid": session_id,
            "stid": step_id,
            "pid": pharmacist.id,
            "desc": desc,
            "now": now,
        },
    )
    # Pure report path: suspend current session and wait inbox decisions.
    db.execute(
        text(
            """
            UPDATE review_sessions
            SET
                status = 'draft',
                notes = TRIM(
                    COALESCE(notes, '') ||
                    CASE WHEN COALESCE(notes, '') = '' THEN '' ELSE ' ; ' END ||
                    :tag
                ),
                updated_at = :now
            WHERE id = :sid
            """
        ),
        {
            "sid": session_id,
            "tag": f"suspended_pending_error=1;latest_error_step={step.step_index}",
            "now": now,
        },
    )
    _append_audit_log(
        db,
        action="review_suspended_by_error_report",
        session_id=session_id,
        pharmacist_id=pharmacist.id,
        detail=f"step_id={step_id}",
    )
    db.commit()
    rid = db.execute(text("SELECT last_insert_rowid()")).scalar_one()
    return ErrorReportCreated(error_report_id=int(rid), status="open")


@router.patch("/{session_id}/status", response_model=ReviewSessionOut)
def patch_session_status(
    db: DbSession,
    pharmacist: CurrentPharmacist,
    session_id: str,
    body: SessionStatusPatch,
) -> ReviewSessionOut:
    s = db.scalar(
        select(ReviewSession)
        .where(ReviewSession.id == session_id)
        .options(
            selectinload(ReviewSession.steps),
            selectinload(ReviewSession.prescription),
        ),
    )
    if s is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Session not found")

    allowed = {"draft", "in_progress", "completed", "cancelled"}
    if body.status not in allowed:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=f"status must be one of {sorted(allowed)}")

    s.status = body.status
    if body.notes and body.notes.strip():
        frag = body.notes.strip()
        prior = (s.notes or "").strip()
        if "suspended_nav_abandon" in frag and "suspended_nav_abandon" not in prior:
            _append_audit_log(
                db,
                action="review_suspended_nav_abandon",
                session_id=session_id,
                pharmacist_id=pharmacist.id,
                detail=f"status={body.status};notes={frag[:240]}",
            )
        s.notes = _merge_review_session_notes(s.notes, body.notes)
    if body.status == "completed":
        all_correct = all(step.match_status == "correct" for step in s.steps) and len(s.steps) > 0
        if all_correct:
            rx = s.prescription
            if rx is not None:
                rx.reviewing_doctor = pharmacist.full_name
                db.add(rx)
                _append_audit_log(
                    db,
                    action="review_completed",
                    session_id=s.id,
                    pharmacist_id=pharmacist.id,
                    detail=f"prescription_id={rx.id};prescription_no={rx.prescription_no};reviewing_doctor={pharmacist.full_name}",
                )
    s.updated_at = now_sqlite_text()
    db.add(s)
    db.commit()
    db.refresh(s)
    return ReviewSessionOut.model_validate(s)


@router.post("/{session_id}/return", response_model=ReviewSessionOut)
def return_session_for_recheck(
    db: DbSession,
    pharmacist_id: CurrentPharmacistId,
    session_id: str,
) -> ReviewSessionOut:
    source = db.scalar(
        select(ReviewSession)
        .where(ReviewSession.id == session_id)
        .options(
            selectinload(ReviewSession.steps),
            selectinload(ReviewSession.prescription),
        ),
    )
    if source is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Session not found")

    issues = [s for s in source.steps if s.match_status in {"incorrect", "needs_review", "pending"}]
    if not issues:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail="No problematic steps to return",
        )

    source.status = "cancelled"
    source.updated_at = now_sqlite_text()
    db.add(source)

    issue_indexes = ",".join(str(s.step_index) for s in issues)
    new_session = create_session_with_specific_steps(
        db,
        source_session=source,
        pharmacist_id=pharmacist_id,
        selected_steps=issues,
        notes=f"return_recheck;parent_session_id={source.id};issue_step_indexes={issue_indexes}",
    )
    _append_audit_log(
        db,
        action="review_returned",
        session_id=source.id,
        pharmacist_id=pharmacist_id,
        detail=f"new_session_id={new_session.id};issue_steps={issue_indexes}",
    )
    _append_audit_log(
        db,
        action="review_recheck_created",
        session_id=new_session.id,
        pharmacist_id=pharmacist_id,
        detail=f"parent_session_id={source.id};issue_steps={issue_indexes}",
    )
    db.commit()
    return ReviewSessionOut.model_validate(new_session)
