"""Shared helpers for the CloudBase migration toolchain.

Every helper is offline-testable: callers may pass any SQLAlchemy ``Engine``
(SQLite fake target in tests, CloudBase adapter in production). Credentials are
never read here except through ``app.core.config.settings`` and are never
included in reports or logs.

Security rules implemented here:
- logs contain only the first 120 characters of SQL, a bind count and request id;
- reports pass through a denylist that removes credential-like keys and values;
- table/identifier names always come from SQLAlchemy metadata, never from input.
"""

from __future__ import annotations

import hashlib
import json
import logging
import re
import sys
from dataclasses import dataclass, field
from datetime import date, datetime, timezone
from decimal import Decimal, InvalidOperation
from pathlib import Path
from typing import Any, Iterable, Mapping, Sequence

TOOLS_DIR = Path(__file__).resolve().parent
BACKEND_ROOT = TOOLS_DIR.parent
REPO_ROOT = BACKEND_ROOT.parent
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))
REPORTS_DIR = REPO_ROOT / "docs" / "cloudbase-split" / "reports"
DEFAULT_SQLITE_DB = BACKEND_ROOT / "wordflow_backend.db"

# Standing up the tools as scripts (``python tools/cloudbase_migrate.py``) puts
# tools/ on sys.path; app/ lives one level up.
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from sqlalchemy import create_engine, event, inspect, text  # noqa: E402
from sqlalchemy.engine import Engine  # noqa: E402
from sqlalchemy.exc import ResourceClosedError  # noqa: E402
from sqlalchemy import types as sqltypes  # noqa: E402
from sqlalchemy.schema import Table  # noqa: E402

from app.core.config import settings  # noqa: E402


UTC = timezone.utc
LOG_SQL_LIMIT = 120

# Anchored so that legitimate table names such as ``token_usage_log`` survive.
_FORBIDDEN_KEY = re.compile(
    r"^(password_hash|refresh_token_hash|api_key|[a-z0-9_]*api_key|[a-z0-9_]*token|"
    r"token|secret|connection_string|database_url)$",
    re.IGNORECASE,
)
_SECRET_VALUE = re.compile(
    r"(ak-[A-Za-z0-9]{10,}|Bearer\s+[A-Za-z0-9._-]{20,}|"
    r"(?:postgres(?:ql)?|sqlite)://[^\s\"']+)",
    re.IGNORECASE,
)


class MigrationError(RuntimeError):
    """Readable migration failure; never carries bind values or credentials."""


# --------------------------------------------------------------------------- #
# Engines and metadata
# --------------------------------------------------------------------------- #

def make_target_engine() -> Engine:
    """Build the engine configured in ``.env`` (CloudBase adapter in cloud mode)."""
    url = settings.database_url.strip()
    if url.startswith("postgresql+cloudbase"):
        import app.database.cloudbase  # noqa: F401  -- registers the dialect

        return create_engine(
            url,
            future=True,
            pool_pre_ping=False,
            pool_size=2,
            max_overflow=2,
            pool_recycle=settings.db_pool_recycle_sec,
        )
    if url.startswith("sqlite"):
        return create_engine(url, future=True)
    return create_engine(
        url,
        future=True,
        pool_pre_ping=True,
        pool_size=2,
        max_overflow=2,
    )


def make_source_engine(path: str | Path) -> Engine:
    """Open a *backup copy* read-only, so opening it cannot alter the source."""
    source = Path(path).resolve()
    if not source.is_file():
        raise MigrationError(f"SQLite 快照不存在: {source.name}")
    engine = create_engine(f"sqlite:///{source.as_posix()}", future=True)

    @event.listens_for(engine, "connect")
    def _query_only(dbapi_connection, _record):
        cursor = dbapi_connection.cursor()
        try:
            cursor.execute("PRAGMA query_only=ON")
        finally:
            cursor.close()

    return engine


def is_cloud(engine: Engine) -> bool:
    return engine.dialect.name == "postgresql" and engine.dialect.driver == "cloudbase"


def target_label(engine: Engine) -> str:
    """A credential-free label for reports: env id only, never a URL or key."""
    if is_cloud(engine):
        env_id = settings.cloudbase_env_id or settings.database_url.split("://", 1)[-1].strip("/")
        return f"cloudbase(env={env_id})"
    return f"{engine.dialect.name}(local)"


def load_tables() -> list[Table]:
    """Import every model module, then return tables in topological order."""
    from app.database.base import Base
    from app.models import all_models, scene_practice, scene_workflow  # noqa: F401

    return list(Base.metadata.sorted_tables)


def quote_ident(name: str) -> str:
    return '"' + name.replace('"', '""') + '"'


def utc_stamp() -> str:
    return datetime.now(UTC).strftime("%Y%m%dT%H%M%SZ%f")


def log_sql(logger: logging.Logger, sql: str, bind_count: int = 0, request_id: str = "") -> None:
    """Log SQL metadata only -- bind values are intentionally never logged."""
    prefix = sql.strip()[:LOG_SQL_LIMIT].replace("\n", " ")
    suffix = f" request_id={request_id}" if request_id else ""
    logger.info("SQL[%d binds]: %s%s", bind_count, prefix, suffix)


# --------------------------------------------------------------------------- #
# Normalization and hashing
# --------------------------------------------------------------------------- #

def normalize_datetime(value: datetime) -> datetime:
    """Naive values are UTC wall clocks; aware values are converted to UTC."""
    if value.tzinfo is None:
        return value.replace(tzinfo=UTC)
    return value.astimezone(UTC)


def canonical_value(value: Any) -> Any:
    """Cross-dialect canonical form used by the full-content hash."""
    if value is None:
        return None
    if isinstance(value, bool):
        return "1" if value else "0"
    if isinstance(value, datetime):
        return normalize_datetime(value).isoformat(timespec="microseconds")
    if isinstance(value, date):
        return value.isoformat()
    if isinstance(value, (int, float, Decimal)):
        try:
            number = Decimal(str(value))
            if number.is_finite():
                return format(number.normalize(), "f")
        except (InvalidOperation, ValueError):
            pass
        return str(value)
    if isinstance(value, (bytes, bytearray)):
        return bytes(value).hex()
    if isinstance(value, (dict, list, tuple)):
        return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False, default=str)
    if isinstance(value, str):
        stripped = value.strip()
        if stripped[:1] in ("{", "["):
            try:
                parsed = json.loads(stripped)
            except (ValueError, TypeError):
                return value
            if isinstance(parsed, (dict, list)):
                return json.dumps(parsed, sort_keys=True, separators=(",", ":"), ensure_ascii=False, default=str)
        return value
    return str(value)


def row_digest(row: Mapping[str, Any]) -> str:
    payload = {key: canonical_value(value) for key, value in row.items()}
    encoded = json.dumps(payload, sort_keys=True, separators=(",", ":"), ensure_ascii=False, default=str)
    return hashlib.sha256(encoded.encode("utf-8")).hexdigest()


def content_digest(rows: Iterable[Mapping[str, Any]]) -> str:
    """Order-independent digest of a table's complete contents."""
    hashes = sorted(row_digest(row) for row in rows)
    return hashlib.sha256("\n".join(hashes).encode("ascii")).hexdigest()


def normalize_binds(table: Table, row: Mapping[str, Any]) -> dict[str, Any]:
    """Bind-time repair: ``timestamptz`` columns must carry explicit UTC."""
    fixed: dict[str, Any] = {}
    for column in table.columns:
        value = row.get(column.key)
        if (
            isinstance(column.type, sqltypes.DateTime)
            and column.type.timezone
            and isinstance(value, datetime)
            and value.tzinfo is None
        ):
            value = value.replace(tzinfo=UTC)
        fixed[column.key] = value
    return fixed


# --------------------------------------------------------------------------- #
# Read helpers (one statement per operation)
# --------------------------------------------------------------------------- #

def fetch_rows(engine: Engine, table: Table) -> list[dict[str, Any]]:
    order_by = [column.asc() for column in table.primary_key.columns]
    statement = table.select().order_by(*order_by) if order_by else table.select()
    with engine.connect() as connection:
        try:
            result = connection.execute(statement)
            return [dict(row) for row in result.mappings().all()]
        except ResourceClosedError:
            return []


def count_rows(engine: Engine, table_names: Sequence[str]) -> dict[str, int]:
    """One ``UNION ALL`` statement for all tables (one gateway round trip)."""
    if not table_names:
        return {}
    parts = [
        f"SELECT '{name}' AS table_name, count(*) AS row_count FROM {quote_ident(name)}"
        for name in table_names
    ]
    sql = " UNION ALL ".join(parts)
    with engine.connect() as connection:
        rows = safe_mappings(connection, sql)
    return {str(row["table_name"]): int(row["row_count"]) for row in rows}


def safe_rows(connection: Any, sql: str, parameters: Mapping[str, Any] | None = None) -> list[Any]:
    """SELECT helper: the gateway returns no cursor description for zero rows."""
    try:
        return connection.execute(text(sql), parameters or {}).all()
    except ResourceClosedError:
        return []


def safe_mappings(connection: Any, sql: str, parameters: Mapping[str, Any] | None = None) -> list[dict[str, Any]]:
    """Column-name keyed rows; the gateway may reorder result keys."""
    return [dict(row._mapping) for row in safe_rows(connection, sql, parameters)]


def safe_first(connection: Any, sql: str, parameters: Mapping[str, Any] | None = None) -> Any | None:
    rows = safe_rows(connection, sql, parameters)
    return rows[0] if rows else None


def safe_scalar(connection: Any, sql: str, parameters: Mapping[str, Any] | None = None) -> Any | None:
    row = safe_first(connection, sql, parameters)
    return row[0] if row is not None else None


def table_exists(engine: Engine, name: str) -> bool:
    with engine.connect() as connection:
        if engine.dialect.name == "postgresql":
            found = safe_scalar(connection, f"SELECT to_regclass('public.{name}')")
        else:
            found = safe_scalar(
                connection,
                "SELECT name FROM sqlite_master WHERE type='table' AND name=:name",
                {"name": name},
            )
    return bool(found)


def existing_table_names(engine: Engine) -> set[str]:
    """One literal-only statement; SQLAlchemy's inspector emits untyped binds that
    the CloudBase gateway rejects with 42P18, so never use it on the gateway."""
    with engine.connect() as connection:
        if engine.dialect.name == "postgresql":
            rows = safe_rows(connection,
                "SELECT c.relname::text FROM pg_class c "
                "JOIN pg_namespace n ON n.oid=c.relnamespace "
                "WHERE n.nspname='public' AND c.relkind='r'"
            )
        else:
            rows = safe_rows(connection, "SELECT name FROM sqlite_master WHERE type='table'")
    return {str(row[0]) for row in rows}


def safe_error(exc: BaseException) -> str:
    """Gateway-safe error text: no SQL text, no bind values, no credentials."""
    if isinstance(exc, MigrationError):
        return str(exc)
    original = getattr(exc, "orig", None) or exc
    message = str(getattr(original, "message", "") or original)
    message = message.split("[SQL:", 1)[0].split("[parameters:", 1)[0].strip()
    return f"{type(original).__name__}: {message[:300]}"


def current_revision(engine: Engine) -> str | None:
    if not table_exists(engine, "alembic_version"):
        return None
    with engine.connect() as connection:
        row = safe_first(connection, "SELECT version_num FROM alembic_version LIMIT 1")
    return str(row[0]) if row and row[0] is not None else None


def head_revision() -> str:
    from app.database.schema_gate import head_revision as _head

    return _head()


def public_object_names(engine: Engine) -> dict[str, list[str]]:
    """Read-only inventory of public tables and sequences (PG only)."""
    if engine.dialect.name != "postgresql":
        return {"tables": [], "sequences": []}
    sql = (
        "SELECT c.relkind::text AS kind, c.relname::text AS name "
        "FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace "
        "WHERE n.nspname='public' AND c.relkind IN ('r','S') ORDER BY 1, 2"
    )
    with engine.connect() as connection:
        objects = safe_mappings(connection, sql)
    tables = [str(row["name"]) for row in objects if str(row["kind"]) == "r"]
    sequences = [str(row["name"]) for row in objects if str(row["kind"]) == "S"]
    return {"tables": tables, "sequences": sequences}


def gateway_ping(engine: Engine) -> bool:
    with engine.connect() as connection:
        return safe_scalar(connection, "SELECT 1") in (1, "1", True, "true")


# --------------------------------------------------------------------------- #
# Schema fingerprint / inventory
# --------------------------------------------------------------------------- #

def type_key_from_sqlalchemy(column_type: Any) -> str:
    # ``BigInteger().with_variant(Integer, "sqlite")`` is a Variant wrapper.
    column_type = getattr(column_type, "impl", column_type)
    if isinstance(column_type, sqltypes.DateTime):
        return "timestamptz" if getattr(column_type, "timezone", False) else "datetime"
    if isinstance(column_type, sqltypes.Date):
        return "date"
    if isinstance(column_type, sqltypes.Boolean):
        return "boolean"
    # BigInteger subclasses Integer, so it has to be tested first.
    if isinstance(column_type, sqltypes.BigInteger):
        return "bigint"
    if isinstance(column_type, sqltypes.Integer):
        return "integer"
    if isinstance(column_type, sqltypes.Float):
        return "float"
    if isinstance(column_type, sqltypes.Numeric):
        return "numeric"
    if isinstance(column_type, sqltypes.JSON):
        return "json"
    if isinstance(column_type, sqltypes.Text):
        return "text"
    if isinstance(column_type, sqltypes.String):
        length = getattr(column_type, "length", None)
        return f"varchar({length})" if length else "varchar"
    return str(column_type).strip().lower()


def type_key_from_text(value: Any) -> str:
    text_value = re.sub(r"\s+", " ", str(value).strip().lower())
    aliases = {
        "character varying": "varchar",
        "timestamp without time zone": "datetime",
        "timestamp with time zone": "timestamptz",
        "timestamptz": "timestamptz",
        "datetime": "datetime",
        "double precision": "float",
        "real": "float",
        "float": "float",
        "bool": "boolean",
        "integer": "integer",
        "int": "integer",
        "bigint": "bigint",
        "jsonb": "json",
        "json": "json",
    }
    match = re.match(r"^([a-z ]+?)(\(\s*\d+\s*\))?$", text_value)
    if match:
        base = aliases.get(match.group(1).strip(), match.group(1).strip())
        suffix = match.group(2) or ""
        return f"{base}{suffix}"
    return aliases.get(text_value, text_value)


def compare_fingerprints(expected: Mapping[str, Mapping[str, str]], actual: Mapping[str, Mapping[str, str]]) -> list[str]:
    diffs: list[str] = []
    for table in sorted(expected):
        if table not in actual:
            diffs.append(f"缺少表 {table}")
            continue
        for column, coltype in expected[table].items():
            found = actual[table].get(column)
            if found is None:
                diffs.append(f"{table}.{column} 缺失")
            elif found != coltype:
                diffs.append(f"{table}.{column} 类型不一致: {found} != {coltype}")
    for table in sorted(set(actual) - set(expected)):
        diffs.append(f"存在未知业务表 {table}")
    return diffs


@dataclass
class SchemaFingerprint:
    """Expected model structure versus reflected database structure."""

    expected: dict[str, dict[str, str]] = field(default_factory=dict)
    actual: dict[str, dict[str, str]] = field(default_factory=dict)
    diffs: list[str] = field(default_factory=list)

    def as_dict(self) -> dict[str, Any]:
        return {"expected": self.expected, "actual": self.actual, "diffs": self.diffs}


def schema_fingerprint(engine: Engine, tables: Sequence[Table] | None = None) -> SchemaFingerprint:
    tables = list(tables) if tables is not None else load_tables()
    dialect_name = engine.dialect.name
    expected: dict[str, dict[str, str]] = {}
    for table in tables:
        columns: dict[str, str] = {}
        for column in table.columns:
            key = type_key_from_sqlalchemy(column.type)
            if dialect_name == "sqlite":
                # SQLite has neither timestamptz nor bigint variants at reflection time.
                key = {"timestamptz": "datetime", "bigint": "integer"}.get(key, key)
            columns[column.key] = key
        expected[table.name] = columns
    actual: dict[str, dict[str, str]] = {}
    if dialect_name == "postgresql":
        names = [table.name for table in tables]
        in_clause = ", ".join("'" + name + "'" for name in names)
        sql = (
            "SELECT table_name::text, column_name::text, data_type::text, "
            "character_maximum_length::text FROM information_schema.columns "
            f"WHERE table_schema='public' AND table_name IN ({in_clause}) "
            "ORDER BY table_name, ordinal_position"
        )
        with engine.connect() as connection:
            rows = safe_mappings(connection, sql)
        for row in rows:
            table_name = str(row["table_name"])
            column_name = str(row["column_name"])
            data_type = row["data_type"]
            length = row["character_maximum_length"]
            key = type_key_from_text(data_type)
            if key == "varchar" and length not in (None, "", "null"):
                key = f"varchar({int(length)})"
            actual.setdefault(str(table_name), {})[str(column_name)] = key
    else:
        inspector = inspect(engine)
        for name in inspector.get_table_names():
            if name == "alembic_version":
                continue
            columns: dict[str, str] = {}
            for column in inspector.get_columns(name):
                key = type_key_from_text(column["type"])
                key = {"timestamptz": "datetime", "bigint": "integer"}.get(key, key)
                columns[column["name"]] = key
            actual[name] = columns
    return SchemaFingerprint(expected=expected, actual=actual, diffs=compare_fingerprints(expected, actual))


def object_inventory(engine: Engine, tables: Sequence[Table]) -> dict[str, dict[str, list[str]]]:
    """Sorted index/constraint inventory, safe to include in a report."""
    inventory: dict[str, dict[str, list[str]]] = {}
    present = existing_table_names(engine)
    if engine.dialect.name == "postgresql":
        names = [table.name for table in tables if table.name in present]
        in_clause = ", ".join("'" + name + "'" for name in names) or "''"
        with engine.connect() as connection:
            index_rows = safe_mappings(connection,
                "SELECT tablename::text, indexname::text FROM pg_indexes "
                f"WHERE schemaname='public' AND tablename IN ({in_clause}) ORDER BY 1, 2"
            )
            constraint_rows = safe_mappings(connection,
                "SELECT c.relname::text, k.conname::text, k.contype::text FROM pg_constraint k "
                "JOIN pg_class c ON c.oid=k.conrelid "
                "JOIN pg_namespace n ON n.oid=c.relnamespace "
                "WHERE n.nspname='public' ORDER BY 1, 2"
            )
        for table in tables:
            if table.name not in present:
                inventory[table.name] = {"missing": ["table"]}
                continue
            indexes = sorted(str(row["indexname"]) for row in index_rows if row["tablename"] == table.name)
            constraints = [row for row in constraint_rows if row["relname"] == table.name]
            inventory[table.name] = {
                "indexes": indexes,
                "primary_key": [column.key for column in table.primary_key.columns],
                "unique": sorted(str(row["conname"]) for row in constraints if row["contype"] == "u"),
                "foreign_keys": sorted(str(row["conname"]) for row in constraints if row["contype"] == "f"),
                "checks": sorted(str(row["conname"]) for row in constraints if row["contype"] == "c"),
            }
        return inventory

    inspector = inspect(engine)
    for table in tables:
        if table.name not in present:
            inventory[table.name] = {"missing": ["table"]}
            continue
        indexes = sorted(
            f"{item['name']}({','.join(item['column_names'])})"
            for item in inspector.get_indexes(table.name)
        )
        pk = inspector.get_pk_constraint(table.name)
        uniques = sorted(
            "(" + ",".join(item["column_names"]) + ")"
            for item in inspector.get_unique_constraints(table.name)
        )
        foreign_keys = sorted(
            f"({','.join(item['constrained_columns'])})->({','.join(item['referred_columns'])})"
            for item in inspector.get_foreign_keys(table.name)
        )
        checks = sorted(str(item.get("name") or "") for item in inspector.get_check_constraints(table.name))
        inventory[table.name] = {
            "indexes": indexes,
            "primary_key": list(pk.get("constrained_columns") or []),
            "unique": uniques,
            "foreign_keys": foreign_keys,
            "checks": checks,
        }
    return inventory


# --------------------------------------------------------------------------- #
# Sequences
# --------------------------------------------------------------------------- #

def sequence_columns(tables: Sequence[Table]) -> list[tuple[str, str]]:
    pairs: list[tuple[str, str]] = []
    for table in tables:
        primary_key = list(table.primary_key.columns)
        if len(primary_key) != 1:
            continue
        column = primary_key[0]
        if isinstance(column.type, (sqltypes.Integer, sqltypes.BigInteger)) and column.autoincrement is not False:
            pairs.append((table.name, column.key))
    return pairs


def max_primary_key(engine: Engine, table_name: str, column_name: str) -> int:
    sql = f"SELECT max({quote_ident(column_name)}) FROM {quote_ident(table_name)}"
    with engine.connect() as connection:
        value = safe_scalar(connection, sql)
    return int(value) if value is not None else 0


def sequence_state(engine: Engine, table_name: str, column_name: str) -> dict[str, Any]:
    """Read last_value/is_called, or report that the backend has no sequences."""
    with engine.connect() as connection:
        if engine.dialect.name == "postgresql":
            sequence_name = safe_scalar(connection,
                "SELECT pg_get_serial_sequence('public."
                + table_name
                + "', '"
                + column_name
                + "')"
            )
            if not sequence_name:
                return {"available": False, "reason": "no sequence"}
            parts = str(sequence_name).split(".")
            safe_name = ".".join(quote_ident(part) for part in parts)
            rows = safe_mappings(connection, f"SELECT last_value::text, is_called::text FROM {safe_name}")
            if not rows:
                return {"available": False, "reason": "sequence unreadable"}
            row = rows[0]
            last_value = int(row["last_value"])
            is_called = str(row["is_called"]).strip().lower() in ("true", "t", "1")
            return {"available": True, "last_value": last_value, "is_called": is_called}
        if not table_exists(engine, "sqlite_sequence"):
            return {"available": False, "reason": "sqlite fixture has no sequence table"}
        row = safe_first(
            connection, "SELECT seq FROM sqlite_sequence WHERE name=:name", {"name": table_name}
        )
    if not row:
        return {"available": True, "last_value": 1, "is_called": False}
    return {"available": True, "last_value": int(row[0]), "is_called": True}


def sequence_is_aligned(state: Mapping[str, Any], maximum: int) -> bool | None:
    if not state.get("available"):
        return None
    last_value = int(state["last_value"])
    is_called = bool(state["is_called"])
    # setval(seq, max+1, false) and a real insert up to max both make nextval = max+1.
    if maximum == 0:
        return last_value == 1 and not is_called
    return (last_value == maximum + 1 and not is_called) or (last_value == maximum and is_called)


def align_sequences(
    engine: Engine,
    *,
    apply: bool = False,
    tables: Sequence[Table] | None = None,
    logger: logging.Logger | None = None,
) -> dict[str, Any]:
    """Align every serial sequence with its table's current maximum key."""
    tables = list(tables) if tables is not None else load_tables()
    results: list[dict[str, Any]] = []
    for table_name, column_name in sequence_columns(tables):
        maximum = max_primary_key(engine, table_name, column_name)
        if engine.dialect.name == "postgresql":
            sql = (
                "SELECT setval(pg_get_serial_sequence('public."
                + table_name
                + "', '"
                + column_name
                + "'), COALESCE((SELECT max("
                + quote_ident(column_name)
                + ") FROM public."
                + quote_ident(table_name)
                + "), 0) + 1, false)"
            )
            binds = 0
        else:
            sql = "sqlite_sequence update/insert for " + table_name
            binds = 2
        if apply and logger is not None:
            log_sql(logger, sql, binds)
        if apply:
            with engine.begin() as connection:
                if engine.dialect.name == "postgresql":
                    safe_scalar(connection, sql)
                elif table_exists(engine, "sqlite_sequence"):
                    connection.execute(
                        text("DELETE FROM sqlite_sequence WHERE name=:name"), {"name": table_name}
                    )
                    if maximum:
                        connection.execute(
                            text("INSERT INTO sqlite_sequence(name, seq) VALUES (:name, :seq)"),
                            {"name": table_name, "seq": maximum},
                        )
        state = sequence_state(engine, table_name, column_name) if apply else {"available": False}
        results.append(
            {
                "table": table_name,
                "column": column_name,
                "max": maximum,
                "statement": sql if not apply else None,
                "state": state if apply else None,
                "aligned": sequence_is_aligned(state, maximum) if apply else None,
                "executed": apply,
            }
        )
    return {"executed": bool(apply), "sequences": results}


# --------------------------------------------------------------------------- #
# Invariants and permissions
# --------------------------------------------------------------------------- #

def check_invariants(engine: Engine, tables: Sequence[Table]) -> list[dict[str, Any]]:
    names = {table.name for table in tables}
    findings: list[dict[str, Any]] = []
    if {"editorial_scenes", "editorial_releases"} <= names:
        sql = (
            'SELECT count(*) FROM "editorial_scenes" s '
            'WHERE s."published_version" > 0 AND NOT EXISTS '
            '(SELECT 1 FROM "editorial_releases" r WHERE r."scene_id"=s."id" '
            'AND r."version"=s."published_version")'
        )
        with engine.connect() as connection:
            count = int(safe_scalar(connection, sql) or 0)
        findings.append(
            {
                "name": "published_version_has_release",
                "severity": "error" if count else "ok",
                "violations": count,
            }
        )
    if {"users", "account_role_audit"} <= names:
        sql = (
            'SELECT count(*) FROM "users" u WHERE u."role" <> \'student\' AND NOT EXISTS '
            '(SELECT 1 FROM "account_role_audit" a WHERE a."subject_id"=u."id")'
        )
        with engine.connect() as connection:
            count = int(safe_scalar(connection, sql) or 0)
        findings.append(
            {
                "name": "non_student_has_role_audit",
                "severity": "warning" if count else "ok",
                "violations": count,
            }
        )
    return findings


def permission_assertions(engine: Engine, tables: Sequence[Table]) -> dict[str, Any]:
    """Negative exposure checks. Non-PG backends are marked not applicable."""
    if engine.dialect.name != "postgresql":
        return {"applicable": False, "rows": [], "violations": []}
    roles = ("anon", "authenticated")
    privileges = ("SELECT", "INSERT")
    parts: list[str] = []
    labels: list[tuple[str, str, str]] = []
    for table in tables:
        for role in roles:
            for privilege in privileges:
                label = f"{table.name}|{role}|{privilege}"
                parts.append(
                    f"has_table_privilege('{role}', 'public.{table.name}', '{privilege}')::text AS \"{label}\""
                )
                labels.append((table.name, role, privilege))
    privacy_sql = "SELECT " + ", ".join(parts)
    rls_sql = (
        "SELECT c.relname::text, c.relrowsecurity::text FROM pg_class c "
        "JOIN pg_namespace n ON n.oid=c.relnamespace "
        "WHERE n.nspname='public' AND c.relkind='r' ORDER BY 1"
    )
    rows: list[dict[str, Any]] = []
    violations: list[str] = []
    with engine.connect() as connection:
        try:
            privacy_rows = safe_mappings(connection, privacy_sql)
        except Exception as exc:  # missing role/table: readable failure, not a crash
            return {"applicable": True, "error": type(exc).__name__, "rows": [], "violations": ["权限检查不可用"]}
        if privacy_rows:
            for table_name, role, privilege in labels:
                label = f"{table_name}|{role}|{privilege}"
                value = privacy_rows[0].get(label)
                granted = str(value).strip().lower() in ("true", "t", "1")
                rows.append({"table": table_name, "role": role, "privilege": privilege, "granted": granted})
                if granted:
                    violations.append(f"{table_name}: {role} 仍拥有 {privilege}")
        try:
            rls_rows = safe_mappings(connection, rls_sql)
        except Exception as exc:
            return {"applicable": True, "error": type(exc).__name__, "rows": rows, "violations": violations + ["RLS 检查不可用"]}
    business_names = {table.name for table in tables}
    rls_map = {
        str(row["relname"]): str(row["relrowsecurity"]).strip().lower() in ("true", "t", "1")
        for row in rls_rows
    }
    for table_name in business_names:
        enabled = rls_map.get(table_name)
        rows.append({"table": table_name, "role": "", "privilege": "ROW_LEVEL_SECURITY", "granted": bool(enabled)})
        if not enabled:
            violations.append(f"{table_name}: 未启用 RLS")
    return {"applicable": True, "rows": rows, "violations": violations}


# --------------------------------------------------------------------------- #
# Reports
# --------------------------------------------------------------------------- #

def sanitize_report(value: Any) -> Any:
    """Remove credential-like keys and values before anything reaches disk."""
    if isinstance(value, Mapping):
        return {
            key: sanitize_report(item)
            for key, item in value.items()
            if not _FORBIDDEN_KEY.search(str(key))
        }
    if isinstance(value, (list, tuple)):
        return [sanitize_report(item) for item in value]
    if isinstance(value, str):
        redacted = _SECRET_VALUE.sub("<redacted>", value)
        return re.sub(r"(password_hash|refresh_token_hash)", "<redacted-field>", redacted, re.IGNORECASE)
    return value


def render_markdown(report: Mapping[str, Any]) -> str:
    safe = sanitize_report(report)
    lines = [f"# {safe.get('title', 'CloudBase 迁移报告')}", ""]
    status = str(safe.get("status", "UNKNOWN"))
    lines += [
        f"- 生成时间（UTC）: `{safe.get('generated_at', '')}`",
        f"- 目标: `{safe.get('target', '')}`",
        f"- 源快照: `{safe.get('source', '')}`",
        f"- Alembic: `{safe.get('alembic', '')}`",
        f"- 结论: **{status}**",
        "",
    ]
    for name, section in safe.items():
        if name in {"title", "generated_at", "target", "source", "alembic", "status"}:
            continue
        lines.append(f"## {name}")
        lines.append("")
        if isinstance(section, Mapping):
            for key, value in section.items():
                lines.append(f"- **{key}**: `{json.dumps(value, ensure_ascii=False, default=str)}`")
        elif isinstance(section, list):
            for item in section:
                lines.append(f"- `{json.dumps(item, ensure_ascii=False, default=str)}`")
        else:
            lines.append(f"`{json.dumps(section, ensure_ascii=False, default=str)}`")
        lines.append("")
    body = "\n".join(lines)
    if _SECRET_VALUE.search(body) or _FORBIDDEN_KEY.search(body):
        raise MigrationError("报告包含被禁止的敏感字段，已拒绝写出")
    return body


def write_report(prefix: str, report: Mapping[str, Any], *, markdown: bool = True) -> dict[str, str]:
    """Write JSON (always) and MD (optional) into docs/cloudbase-split/reports/."""
    safe = sanitize_report(report)
    serialized = json.dumps(safe, ensure_ascii=False, indent=2, default=str)
    if _SECRET_VALUE.search(serialized) or _FORBIDDEN_KEY.search(serialized):
        raise MigrationError("报告包含被禁止的敏感字段，已拒绝写出")
    REPORTS_DIR.mkdir(parents=True, exist_ok=True)
    stamp = str(safe.get("generated_at_stamp") or utc_stamp())
    json_path = REPORTS_DIR / f"{prefix}-{stamp}.json"
    json_path.write_text(serialized + "\n", encoding="utf-8")

    def display_path(path: Path) -> str:
        try:
            return path.relative_to(REPO_ROOT).as_posix()
        except ValueError:
            return path.as_posix()

    paths = {"json": display_path(json_path)}
    if markdown:
        md_path = REPORTS_DIR / f"{prefix}-{stamp}.md"
        md_path.write_text(render_markdown(safe), encoding="utf-8")
        paths["markdown"] = display_path(md_path)
    return paths


def estimate_ddl_statement_count() -> int:
    """Static estimate of Alembic DDL statements (one gateway round trip each)."""
    pattern = re.compile(
        r"\bop\.(create_table|create_index|drop_table|drop_index|add_column|drop_column|"
        r"alter_column|execute|create_unique_constraint|drop_constraint|create_foreign_key)\s*\("
    )
    versions_dir = BACKEND_ROOT / "alembic" / "versions"
    count = 0
    for script in sorted(versions_dir.glob("*.py")):
        count += len(pattern.findall(script.read_text(encoding="utf-8")))
    return count


def diff_plan(source_counts: Mapping[str, int], target_counts: Mapping[str, int] | None) -> list[dict[str, Any]]:
    plan: list[dict[str, Any]] = []
    for table, count in source_counts.items():
        if target_counts is None:
            plan.append({"table": table, "source": count, "target": None, "action": "unknown"})
            continue
        target = target_counts.get(table, 0)
        if count == target:
            action = "skip"
        elif target == 0:
            action = "insert"
        else:
            action = "review"
        plan.append({"table": table, "source": count, "target": target, "action": action})
    return plan
