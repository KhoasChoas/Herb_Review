from __future__ import annotations

import argparse
import sqlite3
from collections import defaultdict
from pathlib import Path


def _repo_root() -> Path:
    return Path(__file__).resolve().parents[2]


def _default_db() -> Path:
    return _repo_root() / "herb_review_system" / "data" / "herb_review.db"


def _fetch_duplicate_groups(conn: sqlite3.Connection) -> list[dict]:
    conn.row_factory = sqlite3.Row
    cur = conn.cursor()
    cur.execute(
        """
        SELECT
            p.prescription_no,
            pi.prescription_id,
            pi.herb_name,
            pi.id,
            pi.line_no,
            pi.dosage,
            pi.usage_method,
            EXISTS(
                SELECT 1
                FROM session_steps ss
                WHERE ss.prescription_item_id = pi.id
            ) AS is_referenced
        FROM prescription_items pi
        JOIN prescriptions p ON p.id = pi.prescription_id
        WHERE EXISTS (
            SELECT 1
            FROM prescription_items x
            WHERE x.prescription_id = pi.prescription_id
              AND x.herb_name = pi.herb_name
            GROUP BY x.prescription_id, x.herb_name
            HAVING COUNT(*) > 1
        )
        ORDER BY pi.prescription_id, pi.herb_name, is_referenced DESC, pi.line_no, pi.id
        """
    )
    rows = cur.fetchall()
    grouped: dict[tuple[int, str], dict] = {}
    for row in rows:
        key = (int(row["prescription_id"]), str(row["herb_name"]))
        group = grouped.setdefault(
            key,
            {
                "prescription_id": int(row["prescription_id"]),
                "prescription_no": str(row["prescription_no"]),
                "herb_name": str(row["herb_name"]),
                "items": [],
            },
        )
        group["items"].append(
            {
                "id": int(row["id"]),
                "line_no": int(row["line_no"]),
                "dosage": row["dosage"],
                "usage_method": row["usage_method"],
                "is_referenced": bool(row["is_referenced"]),
            }
        )
    return list(grouped.values())


def _choose_keep_item(items: list[dict]) -> dict:
    referenced = [x for x in items if x["is_referenced"]]
    pool = referenced if referenced else items
    return min(pool, key=lambda x: (x["line_no"], x["id"]))


def _apply_group(conn: sqlite3.Connection, group: dict) -> tuple[int, int]:
    cur = conn.cursor()
    keep = _choose_keep_item(group["items"])
    delete_ids = [x["id"] for x in group["items"] if x["id"] != keep["id"]]
    if not delete_ids:
        return 0, 0
    reassigned = 0
    for doomed_id in delete_ids:
        cur.execute(
            "UPDATE session_steps SET prescription_item_id = ? WHERE prescription_item_id = ?",
            (keep["id"], doomed_id),
        )
        reassigned += cur.rowcount
    qmarks = ",".join("?" for _ in delete_ids)
    cur.execute(f"DELETE FROM prescription_items WHERE id IN ({qmarks})", delete_ids)
    return reassigned, cur.rowcount


def _recount_herb_kind_count(conn: sqlite3.Connection) -> int:
    cur = conn.cursor()
    cur.execute("SELECT id FROM prescriptions")
    ids = [int(r[0]) for r in cur.fetchall()]
    changed = 0
    for prescription_id in ids:
        cur.execute(
            """
            UPDATE prescriptions
            SET herb_kind_count = (
                SELECT COUNT(*)
                FROM prescription_items pi
                WHERE pi.prescription_id = prescriptions.id
            )
            WHERE id = ?
            """,
            (prescription_id,),
        )
        changed += cur.rowcount
    return changed


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Remove duplicate herbs within each prescription.")
    parser.add_argument("--db", type=Path, default=_default_db(), help="SQLite database path")
    parser.add_argument("--apply", action="store_true", help="Actually update the database")
    args = parser.parse_args(argv)

    if not args.db.exists():
        raise SystemExit(f"数据库不存在: {args.db}")

    conn = sqlite3.connect(args.db)
    try:
        conn.execute("PRAGMA foreign_keys = ON")
        groups = _fetch_duplicate_groups(conn)
        duplicate_rows = sum(max(0, len(g["items"]) - 1) for g in groups)

        print(f"duplicate_groups={len(groups)}")
        print(f"rows_to_remove={duplicate_rows}")
        for group in groups[:30]:
            keep = _choose_keep_item(group["items"])
            print(
                f"prescription_no={group['prescription_no']} prescription_id={group['prescription_id']} "
                f"herb={group['herb_name']} keep_id={keep['id']} keep_line={keep['line_no']}"
            )
            for item in group["items"]:
                mark = "KEEP" if item["id"] == keep["id"] else "DROP"
                ref = " referenced" if item["is_referenced"] else ""
                print(
                    f"  - {mark} id={item['id']} line_no={item['line_no']} dosage={item['dosage']} "
                    f"usage={item['usage_method']}{ref}"
                )
        if len(groups) > 30:
            print(f"... and {len(groups) - 30} more groups")

        if not args.apply:
            print("dry_run=1")
            return 0

        total_reassigned = 0
        total_deleted = 0
        for group in groups:
            reassigned, deleted = _apply_group(conn, group)
            total_reassigned += reassigned
            total_deleted += deleted
        recount_updates = _recount_herb_kind_count(conn)
        conn.commit()
        print(f"reassigned_session_steps={total_reassigned}")
        print(f"deleted_prescription_items={total_deleted}")
        print(f"updated_prescriptions={recount_updates}")
        return 0
    finally:
        conn.close()


if __name__ == "__main__":
    raise SystemExit(main())
