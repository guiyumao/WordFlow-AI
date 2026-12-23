"""Independent read-only verification of a migrated CloudBase database.

Checks: counts, full Python-side canonical content hashes, schema
fingerprint, index/constraint inventory, sequence alignment, invariants,
negative privilege/RLS assertions and ``alembic_version == head``. Reports are
written as JSON + Markdown and never contain row values or credentials.
"""

from __future__ import annotations

import logging
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Sequence

from sqlalchemy import Table
from sqlalchemy.engine import Engine

from cloudbase_common import (
    MigrationError,
    check_invariants,
    content_digest,
    count_rows,
    current_revision,
    existing_table_names,
    fetch_rows,
    head_revision,
    load_tables,
    object_inventory,
    permission_assertions,
    schema_fingerprint,
    sequence_columns,
    sequence_is_aligned,
    sanitize_report,
    sequence_state,
    target_label,
    utc_stamp,
    write_report,
    max_primary_key,
)

logger = logging.getLogger("wordflow.cloudbase.verify")


def verify_target(
    target_engine: Engine,
    *,
    source_engine: Engine | None = None,
    source_label: str = "",
    tables: Sequence[Table] | None = None,
) -> dict[str, Any]:
    """Run every read-only check and return a report dictionary."""
    tables = list(tables) if tables is not None else load_tables()
    names = [table.name for table in tables]
    started = datetime.now(timezone.utc)
    existing = existing_table_names(target_engine)
    present = [table for table in tables if table.name in existing]
    missing = [name for name in names if name not in existing]

    errors: list[str] = []
    warnings: list[str] = []
    notes: list[str] = []

    source_counts = count_rows(source_engine, names) if source_engine is not None else None
    target_counts = count_rows(target_engine, [table.name for table in present])

    source_hashes: dict[str, str] = {}
    target_hashes: dict[str, str] = {}
    for table in tables:
        if source_engine is not None and table.name in (source_counts or {}):
            source_hashes[table.name] = content_digest(fetch_rows(source_engine, table))
        if table.name in existing:
            target_hashes[table.name] = content_digest(fetch_rows(target_engine, table))

    if missing:
        errors.append("云端缺少业务表: " + ", ".join(missing[:10]))
    if source_counts is not None:
        for name in names:
            source_count = int(source_counts.get(name, 0))
            target_count = int(target_counts.get(name, 0))
            if source_count != target_count:
                errors.append(f"{name}: 行数源 {source_count} != 目标 {target_count}")
    for name in sorted(set(source_hashes) & set(target_hashes)):
        if source_hashes[name] != target_hashes[name]:
            errors.append(f"{name}: 全量内容哈希不一致")

    fingerprint = schema_fingerprint(target_engine, tables=tables)
    if fingerprint.diffs:
        errors.extend(fingerprint.diffs[:20])
    inventory = object_inventory(target_engine, tables)

    revision = current_revision(target_engine)
    head = head_revision()
    if revision != head:
        errors.append(f"alembic_version={revision or '空'}，期望 {head}")

    sequences: list[dict[str, Any]] = []
    for table_name, column_name in sequence_columns(tables):
        if table_name not in existing:
            sequences.append(
                {"table": table_name, "column": column_name, "state": {"available": False}, "aligned": None}
            )
            continue
        maximum = max_primary_key(target_engine, table_name, column_name)
        state = sequence_state(target_engine, table_name, column_name)
        aligned = sequence_is_aligned(state, maximum)
        sequences.append({"table": table_name, "column": column_name, "max": maximum, "state": state, "aligned": aligned})
        if aligned is False:
            errors.append(f"{table_name}.{column_name}: 序列未对齐")

    invariants = check_invariants(target_engine, present)
    for finding in invariants:
        if finding["severity"] == "error" and finding["violations"]:
            errors.append(f"{finding['name']}: {finding['violations']} 条违规")
        elif finding["severity"] == "warning" and finding["violations"]:
            warnings.append(f"{finding['name']}: {finding['violations']} 条待人工确认")

    permissions = permission_assertions(target_engine, tables)
    if not permissions.get("applicable"):
        notes.append("非 PostgreSQL 目标，权限/RLS 断言不适用")
    else:
        errors.extend(permissions.get("violations", []))
        if permissions.get("error"):
            notes.append("权限检查返回异常类型 " + str(permissions["error"]))

    if not revision or missing:
        notes.append("云端尚无业务 schema；这是迁移前的预期可读失败，请先执行 apply --apply")
    if source_engine is None:
        notes.append("未提供源快照，跳过行数与内容哈希比对")

    finished = datetime.now(timezone.utc)
    report: dict[str, Any] = {
        "title": "CloudBase 迁移校验报告",
        "generated_at": started.isoformat(),
        "generated_at_stamp": started.strftime("%Y%m%dT%H%M%SZ%f"),
        "status": "FAIL" if errors else "PASS",
        "target": target_label(target_engine),
        "source": source_label or ("SQLite 快照" if source_engine is not None else "未提供"),
        "alembic": f"实际={revision or '空'} head={head}",
        "elapsed_ms": round((finished - started).total_seconds() * 1000, 2),
        "checks": {
            "missing_tables": missing,
            "row_counts": target_counts,
            "source_row_counts": source_counts,
            "diff_tables": sorted(
                name
                for name in names
                if source_counts is not None
                and int(source_counts.get(name, 0)) != int(target_counts.get(name, 0))
            ),
            "content_hashes_source": source_hashes,
            "content_hashes_target": target_hashes,
            "schema": fingerprint.as_dict(),
            "inventory": inventory,
            "sequences": sequences,
            "invariants": invariants,
            "permissions": permissions,
        },
        "errors": errors,
        "warnings": warnings,
        "notes": notes,
        "notes_template": [
            "报告仅包含标识、计数、哈希与结构信息，不含任何行值或密钥。",
            "结构来源 = Alembic 0001-0009；PG 结构指纹经 postgresql+cloudbase 适配器反射。",
        ],
    }
    return sanitize_report(report)


def run_verify(
    target_engine: Engine,
    *,
    sqlite_src: str | Path | None = None,
    write: bool = True,
) -> dict[str, Any]:
    """CLI-facing wrapper: optionally open the backup copy and persist reports."""
    from cloudbase_common import MigrationError, make_source_engine

    source_engine = None
    label = ""
    if sqlite_src:
        path = Path(sqlite_src).resolve()
        if not path.is_file():
            raise MigrationError(f"SQLite 快照不存在: {path.name}")
        source_engine = make_source_engine(path)
        label = f"SQLite 快照 {path.name}"
    try:
        report = verify_target(target_engine, source_engine=source_engine, source_label=label)
    finally:
        if source_engine is not None:
            source_engine.dispose()
    if write:
        report["reports"] = write_report("verify", report)
    return report


def main(argv: list[str] | None = None) -> int:
    import argparse
    import json

    from cloudbase_common import make_target_engine, safe_error

    parser = argparse.ArgumentParser(description="只读校验 CloudBase 迁移结果")
    parser.add_argument("--sqlite-src", default="", help="备份副本 .db 路径（可选）")
    args = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s: %(message)s")
    logging.getLogger("httpx").setLevel(logging.WARNING)
    engine = make_target_engine()
    try:
        report = run_verify(engine, sqlite_src=args.sqlite_src or None)
    except Exception as exc:
        logger.error("校验失败: %s", safe_error(exc))
        return 1
    finally:
        engine.dispose()
    print(json.dumps({
        "status": report["status"],
        "errors": report["errors"][:10],
        "reports": report.get("reports", {}),
    }, ensure_ascii=False))
    return 0 if report["status"] == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
