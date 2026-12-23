"""CloudBase startup schema gate.

Verifies that the remote CloudBase PostgreSQL schema matches the SQLAlchemy
metadata before the service accepts requests. Uses a small number of gateway
round trips: version -> revision -> tables -> columns.
"""

from __future__ import annotations

import re
from pathlib import Path

from alembic.config import Config
from alembic.script import ScriptDirectory
from sqlalchemy import Engine, text
from sqlalchemy import types as sqltypes

from app.core.config import settings
from app.database.base import Base


_TYPE_ALIASES = {
    # Canonical spellings are the PostgreSQL ones, so an information_schema value and
    # a SQLAlchemy type object can be compared without further translation.
    "character varying": "character varying",
    "varchar": "character varying",
    "bigint": "bigint",
    "int8": "bigint",
    "integer": "integer",
    "int4": "integer",
    "smallint": "smallint",
    "int2": "smallint",
    "boolean": "boolean",
    "bool": "boolean",
    "text": "text",
    "json": "json",
    "jsonb": "json",
    "double precision": "double precision",
    "float8": "double precision",
    "float": "double precision",
    "real": "real",
    "float4": "real",
    "numeric": "numeric",
    "decimal": "numeric",
    "date": "date",
    "timestamp with time zone": "timestamp with time zone",
    "timestamptz": "timestamp with time zone",
    "timestamp without time zone": "timestamp without time zone",
    "datetime": "timestamp without time zone",
}

_ACTUAL_COLUMNS_SQL = (
    "select table_name::text, column_name::text, data_type::text, character_maximum_length "
    "from information_schema.columns "
    "where table_schema = 'public' and table_name <> 'alembic_version' "
    "order by table_name, ordinal_position"
)

# Platform-owned relations that exist in every CloudBase PostgreSQL instance.
PLATFORM_TABLES = frozenset({"spatial_ref_sys", "geography_columns", "geometry_columns"})


def _normalize_type(value: object, length: object = None) -> str:
    """Fold SQLAlchemy and information_schema spellings onto one vocabulary."""
    text_value = re.sub(r"\s+", " ", str(value).strip().lower())
    match = re.match(r"^([a-z ]+?)\s*(?:\(\s*(\d+)\s*\))?$", text_value)
    name = match.group(1).strip() if match else text_value
    digits = length if length is not None else (match.group(2) if match else None)
    key = _TYPE_ALIASES.get(name, name)
    if key == "character varying" and digits:
        return f"character varying({digits})"
    return key


def format_type(column: dict) -> str:
    """Normalize a column type into a stable string for comparisons."""
    return _normalize_type(column.get("type"), column.get("length"))


def _type_key(column_type: object) -> str:
    """Model column type -> the same vocabulary ``_normalize_type`` produces.

    ``str(DateTime(timezone=True))`` drops the timezone flag, so the type object has
    to be inspected rather than stringified.
    """
    resolved = getattr(column_type, "impl", column_type)
    if isinstance(resolved, sqltypes.DateTime):
        return "timestamp with time zone" if getattr(resolved, "timezone", False) else "timestamp without time zone"
    if isinstance(resolved, sqltypes.Boolean):
        return "boolean"
    if isinstance(resolved, sqltypes.BigInteger):
        return "bigint"
    if isinstance(resolved, sqltypes.Integer):
        return "integer"
    if isinstance(resolved, sqltypes.Date):
        return "date"
    if isinstance(resolved, sqltypes.Float):
        return "double precision"
    if isinstance(resolved, sqltypes.Numeric):
        return "numeric"
    if isinstance(resolved, sqltypes.JSON):
        return "json"
    if isinstance(resolved, sqltypes.Text):
        return "text"
    if isinstance(resolved, sqltypes.String):
        length = getattr(resolved, "length", None)
        return f"character varying({length})" if length else "character varying"
    return _normalize_type(resolved)


def expected_fingerprint() -> dict[str, dict[str, str]]:
    return {
        table.name: {column.key: _type_key(column.type) for column in table.columns}
        for table in Base.metadata.sorted_tables
    }


def actual_fingerprint(engine: Engine) -> dict[str, dict[str, str]]:
    """Read the remote structure in one bind-free round trip.

    SQLAlchemy's own reflection emits ``ANY (ARRAY[$1, ...])`` bind arrays, which the
    CloudBase gateway cannot bind, so the catalog is read directly instead.
    """
    actual: dict[str, dict[str, str]] = {}
    with engine.connect() as connection:
        rows = connection.execute(text(_ACTUAL_COLUMNS_SQL)).mappings().all()
    for row in rows:
        table = str(row["table_name"])
        if table in PLATFORM_TABLES:
            continue
        actual.setdefault(table, {})[str(row["column_name"])] = _normalize_type(
            row["data_type"], row["character_maximum_length"]
        )
    return actual


def compare_fingerprints(expected: dict, actual: dict) -> list[str]:
    diffs: list[str] = []
    for table in sorted(expected):
        if table not in actual:
            diffs.append(f"缺少表 {table}")
            continue
        for column, coltype in expected[table].items():
            if column not in actual[table]:
                diffs.append(f"{table}.{column} 缺失")
            elif actual[table][column] != coltype:
                diffs.append(f"{table}.{column} 类型不一致: {actual[table][column]} != {coltype}")
        for column in sorted(set(actual[table]) - set(expected[table])):
            diffs.append(f"{table}.{column} 存在多余列")
    for table in sorted(set(actual) - set(expected)):
        diffs.append(f"存在未知业务表 {table}")
    return diffs


def current_revision(engine: Engine) -> str | None:
    with engine.connect() as connection:
        exists = connection.execute(
            text("select to_regclass('public.alembic_version')")
        ).scalar()
        if not exists:
            return None
        row = connection.execute(text("select version_num from alembic_version limit 1")).first()
        return str(row[0]) if row else None


def head_revision() -> str:
    config = Config(str(Path(__file__).resolve().parents[2] / "alembic.ini"))
    return ScriptDirectory.from_config(config).get_current_head()


def run_startup_gate(engine: Engine, *, allow_upgrade: bool | None = None) -> None:
    """Refuse to serve from an unrecognized CloudBase schema."""
    if allow_upgrade is None:
        allow_upgrade = settings.cloudbase_auto_migrate
    current = current_revision(engine)
    head = head_revision()
    if current is None or current != head:
        if not allow_upgrade:
            raise RuntimeError(
                f"CloudBase 数据库版本为 {current or '空'}，期望 {head}。"
                "请运行迁移工具或设置 CLOUDBASE_AUTO_MIGRATE=true。"
            )
        # The normal Alembic startup path below performs the upgrade.
        return
    diffs = compare_fingerprints(expected_fingerprint(), actual_fingerprint(engine))
    if diffs:
        raise RuntimeError("CloudBase 数据库结构与当前模型不一致: " + "；".join(diffs[:20]))
