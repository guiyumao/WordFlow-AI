"""Schema replay and immediate hardening through the CloudBase adapter.

Alembic is the single source of truth for PostgreSQL DDL. Because the gateway
accepts exactly one statement per call, every DDL/hardening statement is sent
separately and there is no cross-statement transaction. Tables are revoked and
RLS-enabled in an ``after_create`` event, i.e. before the next DDL statement,
closing the window where the default ACL exposes a fresh table to ``anon``.
"""

from __future__ import annotations

import logging
from pathlib import Path
from typing import Any, Sequence

from sqlalchemy import Table, event, text
from sqlalchemy.engine import Engine

from cloudbase_common import (
    BACKEND_ROOT,
    MigrationError,
    current_revision,
    estimate_ddl_statement_count,
    head_revision,
    load_tables,
    log_sql,
    quote_ident,
    safe_scalar,
    sequence_columns,
    table_exists,
)

logger = logging.getLogger("wordflow.cloudbase.schema")


def _revoke_and_rls(connection: Any, table_name: str) -> None:
    qualified = f"public.{quote_ident(table_name)}"
    revoke = f"REVOKE ALL ON TABLE {qualified} FROM anon, authenticated"
    rls = f"ALTER TABLE {qualified} ENABLE ROW LEVEL SECURITY"
    log_sql(logger, revoke)
    log_sql(logger, rls)
    connection.execute(text(revoke))
    connection.execute(text(rls))


def _revoke_sequences(connection: Any, tables: Sequence[Table]) -> list[str]:
    statements: list[str] = []
    for table_name, column_name in sequence_columns(tables):
        sequence_name = safe_scalar(connection,
            "SELECT pg_get_serial_sequence('public."
            + table_name
            + "', '"
            + column_name
            + "')"
        )
        if not sequence_name:
            continue
        parts = str(sequence_name).split(".")
        safe_name = ".".join(quote_ident(part) for part in parts)
        sql = f"REVOKE ALL ON SEQUENCE {safe_name} FROM anon, authenticated"
        log_sql(logger, sql)
        connection.execute(text(sql))
        statements.append(sql)
    return statements


def harden_existing(engine: Engine, *, tables: Sequence[Table] | None = None,
                    hardening_defaults: bool = False) -> dict[str, Any]:
    """Idempotent hardening, also used when the schema was already at head."""
    tables = list(tables) if tables is not None else load_tables()
    if engine.dialect.name != "postgresql":
        return {"applicable": False, "tables": 0, "sequences": 0, "default_privileges": False}
    revoked_tables: list[str] = []
    sequence_statements: list[str] = []
    defaults_applied = False
    with engine.connect() as connection:
        for table in tables:
            if not table_exists(engine, table.name):
                continue
            _revoke_and_rls(connection, table.name)
            revoked_tables.append(table.name)
        sequence_statements = _revoke_sequences(connection, tables)
        if hardening_defaults:
            role = str(safe_scalar(connection, "SELECT current_user::text") or "")
            if role:
                for object_type in ("TABLES", "SEQUENCES"):
                    sql = (
                        f"ALTER DEFAULT PRIVILEGES FOR ROLE {quote_ident(role)} IN SCHEMA public "
                        f"REVOKE ALL ON {object_type} FROM anon, authenticated"
                    )
                    log_sql(logger, sql)
                    connection.execute(text(sql))
            defaults_applied = True
        connection.commit()
    return {
        "applicable": True,
        "tables": len(revoked_tables),
        "sequences": len(sequence_statements),
        "default_privileges": defaults_applied,
    }


def prepare_schema(
    engine: Engine,
    *,
    apply: bool = False,
    reset_schema: bool = False,
    hardening_defaults: bool = False,
) -> dict[str, Any]:
    """Plan (dry-run) or execute the full ``alembic upgrade head`` step."""
    from alembic import command
    from alembic.config import Config

    tables = load_tables()
    revision = current_revision(engine)
    head = head_revision()
    existing = [table.name for table in tables if table_exists(engine, table.name)]
    estimated = estimate_ddl_statement_count()

    if revision == head:
        status = "already-at-head"
    elif revision is None and existing and not reset_schema:
        raise MigrationError(
            "public 中已存在业务表但缺少 alembic_version，拒绝继续。"
            "确认这些表可丢弃后重跑并指定 --reset-schema。"
        )
    else:
        status = "upgrade-required"

    plan: dict[str, Any] = {
        "title": "CloudBase Schema 步骤",
        "generated_at": "",
        "status": status,
        "target": "",
        "source": "",
        "alembic": f"{revision or '空'} -> {head}",
        "revision_before": revision,
        "head": head,
        "existing_business_tables": len(existing),
        "ddl_estimated_statements": estimated,
        "gateway_note": "网关一次仅接受一条语句；每条约一次 HTTP 往返，无跨语句事务。",
        "reset_schema_requested": bool(reset_schema),
        "hardening_defaults_requested": bool(hardening_defaults),
        "executed": bool(apply),
        "statements": [],
        "hardening": {"applicable": False, "tables": 0, "sequences": 0, "default_privileges": False},
    }

    if not apply:
        plan["statements"] = [
            "alembic upgrade head（逐 DDL 语句，经 postgresql+cloudbase 适配器）",
            "建表后立即: REVOKE ALL ON TABLE public.<t> FROM anon, authenticated",
            "建表后立即: ALTER TABLE public.<t> ENABLE ROW LEVEL SECURITY",
            "建表后立即: REVOKE ALL ON SEQUENCE public.<seq> FROM anon, authenticated",
        ]
        if status == "already-at-head":
            plan["statements"].insert(0, "跳过 alembic upgrade（版本已是 head）")
        return plan

    if reset_schema and existing:
        logger.warning("reset-schema: 删除 %d 张业务表（CASCADE）", len(existing))
        with engine.connect() as connection:
            for name in reversed([table.name for table in tables if table.name in existing]):
                sql = f"DROP TABLE IF EXISTS public.{quote_ident(name)} CASCADE"
                log_sql(logger, sql)
                connection.execute(text(sql))
            if table_exists(engine, "alembic_version"):
                connection.execute(text("DROP TABLE IF EXISTS public.alembic_version CASCADE"))
            connection.commit()

    created: list[str] = []

    def _after_create(target: Table, connection: Any, **_kwargs: Any) -> None:
        # Registered on the Table class, so Alembic's transient tables are covered.
        if getattr(connection.dialect, "driver", "") != "cloudbase":
            return
        if target.name == "alembic_version":
            return
        _revoke_and_rls(connection, target.name)
        _revoke_sequences(connection, [target])
        created.append(target.name)

    if status != "already-at-head":
        config = Config(str(BACKEND_ROOT / "alembic.ini"))
        config.attributes["connection"] = None
        event.listen(Table, "after_create", _after_create)
        try:
            with engine.connect() as connection:
                config.attributes["connection"] = connection
                command.upgrade(config, "head")
        finally:
            event.remove(Table, "after_create", _after_create)

    plan["hardening"] = harden_existing(
        engine, tables=tables, hardening_defaults=hardening_defaults
    )
    plan["created_with_immediate_hardening"] = created
    plan["revision_after"] = current_revision(engine)
    if plan["revision_after"] != head:
        raise MigrationError(
            f"schema 执行后版本为 {plan['revision_after'] or '空'}，期望 {head}；请重跑 apply。"
        )
    return plan
