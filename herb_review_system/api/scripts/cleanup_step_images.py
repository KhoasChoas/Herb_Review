from __future__ import annotations

import argparse
from pathlib import Path
import sys

from sqlalchemy import select

ROOT_DIR = Path(__file__).resolve().parents[1]
if str(ROOT_DIR) not in sys.path:
    sys.path.insert(0, str(ROOT_DIR))

from app.database import SessionLocal
from app.config import settings
from app.models import SessionStep
from app.services.step_image_store import WEB_PREFIX


def _referenced_image_paths() -> tuple[set[Path], list[str], list[str]]:
    storage_dir = settings.herb_step_image_storage_dir.resolve()
    referenced: set[Path] = set()
    invalid_uris: list[str] = []
    external_uris: list[str] = []
    with SessionLocal() as db:
        rows = db.scalars(select(SessionStep.image_uri).where(SessionStep.image_uri.is_not(None))).all()
    for uri in rows:
        if not uri:
            invalid_uris.append("")
            continue
        if not uri.startswith(f"{WEB_PREFIX}/"):
            external_uris.append(uri)
            continue
        relative = uri.removeprefix(f"{WEB_PREFIX}/").strip("/")
        if not relative:
            invalid_uris.append(uri)
            continue
        path = (storage_dir / relative).resolve()
        try:
            path.relative_to(storage_dir)
        except ValueError:
            invalid_uris.append(uri)
            continue
        referenced.add(path)
    return referenced, invalid_uris, external_uris


def _disk_image_paths(storage_dir: Path) -> set[Path]:
    if not storage_dir.exists():
        return set()
    return {p.resolve() for p in storage_dir.rglob("*") if p.is_file()}


def _prune_empty_dirs(storage_dir: Path) -> int:
    removed = 0
    if not storage_dir.exists():
        return removed
    for path in sorted((p for p in storage_dir.rglob("*") if p.is_dir()), key=lambda x: len(x.parts), reverse=True):
        try:
            next(path.iterdir())
        except StopIteration:
            path.rmdir()
            removed += 1
    return removed


def main() -> int:
    parser = argparse.ArgumentParser(description="Scan and optionally delete orphan herb step images.")
    parser.add_argument("--apply", action="store_true", help="Actually delete orphan files. Default is dry-run.")
    parser.add_argument("--prune-empty-dirs", action="store_true", help="Remove empty date directories after delete.")
    args = parser.parse_args()

    storage_dir = settings.herb_step_image_storage_dir.resolve()
    referenced, invalid_uris, external_uris = _referenced_image_paths()
    on_disk = _disk_image_paths(storage_dir)
    missing = sorted(str(p) for p in referenced if not p.exists())
    orphaned = sorted(p for p in on_disk if p not in referenced)

    print(f"storage_dir={storage_dir}")
    print(f"db_referenced={len(referenced)}")
    print(f"disk_files={len(on_disk)}")
    print(f"orphan_files={len(orphaned)}")
    print(f"missing_files={len(missing)}")
    print(f"invalid_uris={len(invalid_uris)}")
    print(f"external_uris={len(external_uris)}")

    if invalid_uris:
        print("\nInvalid image_uri values:")
        for uri in invalid_uris[:20]:
            print(f"  - {uri}")
        if len(invalid_uris) > 20:
            print(f"  ... and {len(invalid_uris) - 20} more")

    if external_uris:
        print("\nExternal/non-static image_uri values (kept untouched):")
        for uri in external_uris[:20]:
            print(f"  - {uri}")
        if len(external_uris) > 20:
            print(f"  ... and {len(external_uris) - 20} more")

    if missing:
        print("\nReferenced in DB but missing on disk:")
        for item in missing[:20]:
            print(f"  - {item}")
        if len(missing) > 20:
            print(f"  ... and {len(missing) - 20} more")

    if orphaned:
        print("\nOrphan files:")
        for path in orphaned[:50]:
            print(f"  - {path}")
        if len(orphaned) > 50:
            print(f"  ... and {len(orphaned) - 50} more")

    if not args.apply:
        print("\nDry-run only. Re-run with --apply to delete orphan files.")
        return 0

    deleted = 0
    for path in orphaned:
        path.unlink(missing_ok=True)
        deleted += 1

    print(f"\nDeleted orphan files: {deleted}")

    if args.prune_empty_dirs:
        removed_dirs = _prune_empty_dirs(storage_dir)
        print(f"Removed empty directories: {removed_dirs}")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
