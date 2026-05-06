from __future__ import annotations

import re
from fastapi import APIRouter, Query
from sqlalchemy import select, text
from sqlalchemy.orm import selectinload

from app.deps import DbSession
from app.models import ReviewSession
from app.schemas.analytics import DirectorAuditLogRow, DirectorErrorTimelineRow, DirectorWorkRow

router = APIRouter()
_PARENT_SESSION_RE = re.compile(r"(?:^|[;,\s])parent_session_id=([^;,\s]+)")
_SOURCE_STEP_RE = re.compile(r"来源步骤\s*(\d+)")


def _parent_session_id(notes: str | None) -> str | None:
    if not notes:
        return None
    m = _PARENT_SESSION_RE.search(notes)
    return m.group(1).strip() if m else None


def _source_step_index(comment: str | None, fallback: int) -> int:
    if comment:
        m = _SOURCE_STEP_RE.search(comment)
        if m:
            return int(m.group(1))
    return fallback


def _load_all_sessions(db: DbSession) -> list[ReviewSession]:
    return db.scalars(
        select(ReviewSession)
        .options(
            selectinload(ReviewSession.steps),
            selectinload(ReviewSession.prescription),
        )
        .order_by(ReviewSession.created_at.desc(), ReviewSession.id.desc()),
    ).all()


def _chain_ids_for_session_id(sessions: list[ReviewSession], session_id: str) -> list[str]:
    by_id = {str(s.id): s for s in sessions}
    child_map: dict[str, list[ReviewSession]] = {}
    for s in sessions:
        parent_id = _parent_session_id(s.notes)
        if parent_id:
            child_map.setdefault(parent_id, []).append(s)
    current = by_id.get(session_id)
    if current is None:
        return [session_id]
    while True:
        parent_id = _parent_session_id(current.notes)
        parent = by_id.get(parent_id or "")
        if parent is None:
            break
        current = parent
    chain = [str(current.id)]
    while True:
        children = sorted(child_map.get(str(current.id), []), key=lambda x: (x.created_at, x.id))
        if not children:
            break
        current = children[-1]
        chain.append(str(current.id))
    return chain


@router.get("/director/work-overview", response_model=list[DirectorWorkRow])
def director_work_overview(
    db: DbSession,
    limit: int = Query(default=100, ge=1, le=500),
    offset: int = Query(default=0, ge=0),
) -> list[DirectorWorkRow]:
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
        )
    )
    sessions = [s for s in _load_all_sessions(db) if not (s.notes or "").startswith("seed:")]
    by_id = {str(s.id): s for s in sessions}
    latest_leaf_by_root: dict[str, ReviewSession] = {}
    for s in sessions:
        sid = str(s.id)
        has_child = any(_parent_session_id(x.notes) == sid for x in sessions)
        if has_child:
            continue
        chain_ids = _chain_ids_for_session_id(sessions, sid)
        root_id = chain_ids[0]
        prev = latest_leaf_by_root.get(root_id)
        if prev is None or (s.created_at, s.id) > (prev.created_at, prev.id):
            latest_leaf_by_root[root_id] = s

    rows: list[DirectorWorkRow] = []
    for leaf in sorted(latest_leaf_by_root.values(), key=lambda x: (x.created_at, x.id), reverse=True)[offset : offset + limit]:
        chain_ids = _chain_ids_for_session_id(sessions, str(leaf.id))
        chain_sessions = [by_id[sid] for sid in chain_ids if sid in by_id]
        root = chain_sessions[0]
        root = chain_sessions[0]
        root_index_by_item_id: dict[int, int] = {}
        for st in root.steps:
            if st.prescription_item_id is not None:
                root_index_by_item_id[int(st.prescription_item_id)] = int(st.step_index)
        merged_steps: dict[tuple[str, int], object] = {}
        manual_fix = 0
        for s in chain_sessions:
            extras = db.execute(
                text(
                    """
                    SELECT er.step_id AS step_id, er.status AS report_status, rv.decision AS decision
                    FROM error_reports er
                    LEFT JOIN error_report_reviews rv ON rv.error_report_id = er.id
                    WHERE er.session_id = :sid
                    """
                ),
                {"sid": s.id},
            ).fetchall()
            extra_by_step = {int(r._mapping["step_id"]): dict(r._mapping) for r in extras}
            for step in s.steps:
                parsed_idx = _source_step_index(step.reviewer_comment, step.step_index)
                if step.prescription_item_id is not None:
                    item_id = int(step.prescription_item_id)
                    key = ("item", item_id)
                else:
                    key = ("idx", parsed_idx)
                merged_steps[key] = step
                comment = step.reviewer_comment or ""
                if (
                    "manual_fix" in comment
                    or "inbox_adjust" in comment
                    or "adjust" in comment
                    or extra_by_step.get(step.id, {}).get("decision") == "adjust_recognition"
                ):
                    manual_fix += 1
        counts = {
            "step_total": len(merged_steps),
            "step_correct": sum(1 for s in merged_steps.values() if getattr(s, "match_status", None) == "correct"),
            "step_incorrect": sum(1 for s in merged_steps.values() if getattr(s, "match_status", None) == "incorrect"),
            "step_needs_review": sum(1 for s in merged_steps.values() if getattr(s, "match_status", None) == "needs_review"),
        }
        sid_params = {f"s{i}": sid for i, sid in enumerate(chain_ids)}
        sid_list = ",".join(f":s{i}" for i in range(len(chain_ids)))
        err_counts = db.execute(
            text(
                f"""
                SELECT
                    COUNT(*) AS filed,
                    SUM(CASE WHEN status != 'resolved' THEN 1 ELSE 0 END) AS pending,
                    SUM(CASE WHEN status = 'resolved' THEN 1 ELSE 0 END) AS resolved
                FROM error_reports
                WHERE session_id IN ({sid_list})
                """
            ),
            sid_params,
        ).first()
        return_count = db.execute(
            text(
                f"""
                SELECT COUNT(*)
                FROM review_audit_logs
                WHERE session_id IN ({sid_list})
                  AND action IN ('review_returned', 'error_inbox_auto_return')
                """
            ),
            sid_params,
        ).scalar_one()
        reviewer = db.execute(
            text(
                f"""
                SELECT p.full_name AS full_name, p.employee_id AS employee_id
                FROM review_audit_logs al
                JOIN pharmacists p ON p.id = al.pharmacist_id
                WHERE al.session_id IN ({sid_list})
                  AND al.action IN ('review_completed', 'error_inbox_auto_pass', 'error_inbox_auto_return')
                ORDER BY al.created_at DESC, al.id DESC
                LIMIT 1
                """
            ),
            sid_params,
        ).first()
        creator = db.execute(
            text(
                """
                SELECT full_name AS full_name, employee_id AS employee_id
                FROM pharmacists
                WHERE id = :pid
                LIMIT 1
                """
            ),
            {"pid": root.created_by_pharmacist_id},
        ).first()
        rows.append(
            DirectorWorkRow(
                session_id=str(leaf.id),
                session_started_at=root.created_at,
                session_status=leaf.status,
                prescription_no=root.prescription.prescription_no if root.prescription else None,
                patient_name=root.prescription.patient_name if root.prescription else None,
                diagnosis=root.prescription.diagnosis if root.prescription else None,
                created_by_name=creator._mapping["full_name"] if creator else None,
                created_by_employee_id=creator._mapping["employee_id"] if creator else None,
                step_total=counts["step_total"],
                step_correct=counts["step_correct"],
                step_incorrect=counts["step_incorrect"],
                step_needs_review=counts["step_needs_review"],
                step_manual_fix=manual_fix,
                error_reports_filed=int(err_counts._mapping["filed"] or 0) if err_counts else 0,
                error_reports_pending=int(err_counts._mapping["pending"] or 0) if err_counts else 0,
                error_reports_resolved=int(err_counts._mapping["resolved"] or 0) if err_counts else 0,
                return_count=int(return_count or 0),
                reviewing_doctor=reviewer._mapping["full_name"] if reviewer else (root.prescription.reviewing_doctor if root.prescription else None),
                reviewing_doctor_employee_id=reviewer._mapping["employee_id"] if reviewer else None,
            )
        )
    return rows


@router.get("/director/error-timeline", response_model=list[DirectorErrorTimelineRow])
def director_error_timeline(
    db: DbSession,
    limit: int = Query(default=100, ge=1, le=500),
    offset: int = Query(default=0, ge=0),
) -> list[DirectorErrorTimelineRow]:
    result = db.execute(
        text(
            "SELECT * FROM director_error_resolution_timeline "
            "ORDER BY reported_at DESC LIMIT :lim OFFSET :off",
        ),
        {"lim": limit, "off": offset},
    )
    rows = [DirectorErrorTimelineRow.model_validate(dict(r._mapping)) for r in result]
    return rows


@router.get("/director/audit-logs", response_model=list[DirectorAuditLogRow])
def director_audit_logs(
    db: DbSession,
    session_id: str | None = Query(default=None, description="仅查看指定复核会话的审计记录；不传则返回全局最近记录"),
    limit: int = Query(default=200, ge=1, le=500),
    offset: int = Query(default=0, ge=0),
) -> list[DirectorAuditLogRow]:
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
        )
    )
    sid = (session_id or "").strip()
    sessions = _load_all_sessions(db) if sid else []
    session_ids = _chain_ids_for_session_id(sessions, sid) if sid else []
    base_sql = """
        SELECT
            al.id AS id,
            al.action AS action,
            al.session_id AS session_id,
            al.detail AS detail,
            al.created_at AS created_at,
            p.full_name AS pharmacist_name,
            p.employee_id AS pharmacist_employee_id
        FROM review_audit_logs al
        JOIN pharmacists p ON p.id = al.pharmacist_id
    """
    if sid:
        sid_params = {f"s{i}": x for i, x in enumerate(session_ids)}
        sid_list = ",".join(f":s{i}" for i in range(len(session_ids)))
        result = db.execute(
            text(base_sql + f" WHERE al.session_id IN ({sid_list}) ORDER BY al.created_at DESC, al.id DESC LIMIT :lim OFFSET :off"),
            {**sid_params, "lim": limit, "off": offset},
        )
    else:
        result = db.execute(
            text(base_sql + " ORDER BY al.created_at DESC, al.id DESC LIMIT :lim OFFSET :off"),
            {"lim": limit, "off": offset},
        )
    return [DirectorAuditLogRow.model_validate(dict(r._mapping)) for r in result]
