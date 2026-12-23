"""Create a point-in-time SQLite backup without ever modifying the source.

The live ``wordflow_backend.db`` may have un-checkpointed WAL data. Copying
only the main file loses rows; opening the live file for checkpointing would
modify it. This tool copies the ``.db``/``-wal``/``-shm`` triple with
``shutil.copy2`` and performs all SQLite maintenance on the *copy*.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import logging
import shutil
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from cloudbase_common import (
    BACKEND_ROOT,
    DEFAULT_SQLITE_DB,
    REPO_ROOT,
    MigrationError,
    load_tables,
    quote_ident,
    utc_stamp,
)

logger = logging.getLogger("wordflow.cloudbase.backup")
SUFFIXES = ("", "-wal", "-shm")


def _sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _file_record(path: Path) -> dict[str, Any]:
    stat = path.stat()
    return {
        "name": path.name,
        "bytes": stat.st_size,
        "sha256": _sha256(path),
        "mtime_utc": datetime.fromtimestamp(stat.st_mtime, timezone.utc).isoformat(),
    }


def backup_sqlite(source: str | Path | None = None, *, stamp: str | None = None) -> dict[str, Any]:
    """Copy the triple into backup/<utc>/ and verify the copy in isolation."""
    import sqlite3

    src = Path(source).resolve() if source else DEFAULT_SQLITE_DB.resolve()
    if not src.is_file():
        raise MigrationError(f"源 SQLite 不存在: {src.name}")

    destination_dir = REPO_ROOT / "docs" / "cloudbase-split" / "backup" / (stamp or utc_stamp())
    if destination_dir.resolve() == src.parent.resolve():
        raise MigrationError("备份目标目录与源目录相同，拒绝覆盖源文件")
    destination_dir.mkdir(parents=True, exist_ok=True)

    source_records: list[dict[str, Any]] = []
    copied: list[str] = []
    for suffix in SUFFIXES:
        candidate = Path(str(src) + suffix)
        if not candidate.is_file():
            continue
        record = _file_record(candidate)
        record["name"] = src.name + suffix
        source_records.append(record)
        target = destination_dir / record["name"]
        shutil.copy2(candidate, target)
        copied.append(target.name)

    dest_db = destination_dir / src.name
    if not dest_db.is_file():
        raise MigrationError("备份缺少主 .db 文件")

    # All maintenance below runs on the copy. The source file is never opened.
    connection = sqlite3.connect(f"file:{dest_db.as_posix()}?mode=rw", uri=True)
    try:
        checkpoint = connection.execute("PRAGMA wal_checkpoint(TRUNCATE)").fetchone()
        integrity = connection.execute("PRAGMA integrity_check").fetchone()
        integrity_text = str(integrity[0]) if integrity else "unknown"
        table_names = [table.name for table in load_tables()]
        counts: dict[str, int] = {}
        for name in table_names:
            present = connection.execute(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", (name,)
            ).fetchone()
            if present:
                counts[name] = int(connection.execute(f"SELECT count(*) FROM {quote_ident(name)}").fetchone()[0])
            else:
                counts[name] = 0
    finally:
        connection.close()

    report: dict[str, Any] = {
        "title": "CloudBase SQLite 备份校验",
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "status": "PASS" if integrity_text == "ok" else "FAIL",
        "source": src.relative_to(BACKEND_ROOT).as_posix() if src.is_relative_to(BACKEND_ROOT) else src.name,
        "target": f"backup/{destination_dir.name}",
        "files": source_records,
        "copied": copied,
        "checkpoint": {"busy": checkpoint[0], "log": checkpoint[1], "checkpointed": checkpoint[2]},
        "integrity_check": integrity_text,
        "tables": len(counts),
        "rows": counts,
        "total_rows": sum(counts.values()),
        "notes": ["源文件仅以二进制方式读取；checkpoint/integrity_check 只在备份副本上执行。"],
    }
    return report


def main(argv: list[str] | None = None) -> int:
    from cloudbase_common import write_report

    parser = argparse.ArgumentParser(description="安全备份 SQLite 三件套（只读源文件）")
    parser.add_argument("--sqlite-src", default="", help="源 .db 路径（默认 wordflow_backend.db）")
    args = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s: %(message)s")
    try:
        report = backup_sqlite(args.sqlite_src or None)
        paths = write_report("backup", report)
    except MigrationError as exc:
        logger.error("备份失败: %s", exc)
        return 1
    print(json.dumps({"status": report["status"], "backup": report["target"], "reports": paths}, ensure_ascii=False))
    return 0 if report["status"] == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
