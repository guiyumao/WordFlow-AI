"""Topologically ordered, idempotent data migration with UTC bind repair.

One multi-row statement per table is compiled by the CloudBase dialect so
pyformat binds become ``$n`` and type casts remain explicit. With no gateway
transaction available, ``ON CONFLICT DO NOTHING`` makes a failed/retried run
safe: rows already present are never overwritten.
"""

from __future__ import annotations

import logging
import time
from typing import Any, Sequence

from sqlalchemy import Table
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlalchemy.engine import Engine

from cloudbase_common import (
    MigrationError,
    align_sequences,
    count_rows,
    existing_table_names,
    fetch_rows,
    load_tables,
    log_sql,
    normalize_binds,
)

logger = logging.getLogger("wordflow.cloudbase.data")


def build_insert(table: Table, *, dialect_name: str, replace_rows: bool = False):
    """Dialect-aware single-statement insert with PK conflict handling."""
    key_names = [column.key for column in table.primary_key.columns]
    factory = pg_insert if dialect_name == "postgresql" else sqlite_insert
    statement = factory(table)
    if replace_rows:
        assignment = {
            column.key: statement.excluded[column.key]
            for column in table.columns
            if column.key not in key_names
        }
        return statement.on_conflict_do_update(index_elements=key_names, set_=assignment)
    return statement.on_conflict_do_nothing(index_elements=key_names)


def migrate_data(
    source_engine: Engine,
    target_engine: Engine,
    *,
    apply: bool = False,
    replace_rows: bool = False,
    tables: Sequence[Table] | None = None,
    logger_override: logging.Logger | None = None,
) -> dict[str, Any]:
    """Plan or execute the data step; the source engine must be a backup copy."""
    active_logger = logger_override if logger_override is not None else logger
    tables = list(tables) if tables is not None else load_tables()
    names = [table.name for table in tables]
    started = time.perf_counter()

    existing = existing_table_names(target_engine)
    missing = [name for name in names if name not in existing]
    source_counts = count_rows(source_engine, names)
    target_counts = count_rows(target_engine, [name for name in names if name in existing]) if not missing else {}

    results: list[dict[str, Any]] = []
    for table in tables:
        if table.name not in existing:
            results.append({"table": table.name, "skipped": "云端缺少该表", "rows": source_counts.get(table.name, 0)})
            continue
        rows = fetch_rows(source_engine, table)
        if not rows:
            results.append({"table": table.name, "rows": 0, "statements": 0, "changed_rows": 0, "elapsed_ms": 0.0})
            continue
        bound_rows = [normalize_binds(table, row) for row in rows]
        statement = build_insert(
            table, dialect_name=target_engine.dialect.name, replace_rows=replace_rows
        ).values(bound_rows)
        compiled = statement.compile(dialect=target_engine.dialect)
        bind_count = len(compiled.params)
        statement_text = str(compiled)
        log_sql(active_logger, statement_text, bind_count)
        table_started = time.perf_counter()
        changed_rows = 0
        if apply:
            with target_engine.begin() as connection:
                result = connection.execute(statement)
                changed_rows = int(result.rowcount or 0)
        results.append(
            {
                "table": table.name,
                "rows": len(rows),
                "statements": 1,
                "changed_rows": changed_rows if apply else None,
                "bind_count": bind_count,
                "mode": "DO UPDATE" if replace_rows else "DO NOTHING",
                "elapsed_ms": round((time.perf_counter() - table_started) * 1000, 2),
            }
        )

    if apply and missing:
        raise MigrationError("目标缺少业务表 " + ", ".join(missing[:5]) + "；请先执行 schema 步骤。")

    sequence_result = align_sequences(
        target_engine, apply=apply, tables=tables, logger=active_logger
    )
    return {
        "executed": bool(apply),
        "replace_rows": bool(replace_rows),
        "source_counts": source_counts,
        "target_counts_before": target_counts if not missing else None,
        "missing_target_tables": missing,
        "tables": results,
        "total_rows_planned": sum(item.get("rows", 0) for item in results),
        "total_statements": sum(item.get("statements", 0) for item in results),
        "sequences": sequence_result,
        "elapsed_ms": round((time.perf_counter() - started) * 1000, 2),
    }
