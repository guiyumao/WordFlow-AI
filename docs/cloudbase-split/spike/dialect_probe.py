"""Offline prototype: SQLAlchemy dialect + DBAPI over a single-statement SQL gateway.

No network, no database, no writes to the product. It proves the four mechanics the
design relies on, using the real ORM models and the real Session/ORM flush path:

  1. a DBAPI with paramstyle='pyformat' registered as `postgresql+cloudbase`
     -> SQLAlchemy compiles `%(name)s` casts and the DBAPI rewrites them to `$n`
  2. autoincrement INSERT via the ORM returns the new id from `INSERT ... RETURNING id`
  3. `UPDATE ... ` gets a synthetic `RETURNING 1` so `CursorResult.rowcount` is exact
     (needed by scene_workflow.reserve()'s optimistic lock)
  4. `dialect.colspecs` turns ISO timestamp strings into datetime objects and lets
     native JSON objects pass through untouched (no model changes)

Run:  .venv/Scripts/python.exe ..\\..\\docs\\cloudbase-split\\spike\\dialect_probe.py
"""
from __future__ import annotations

import json
import os
import re
import sys
import types
from datetime import date, datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "wordflow-backend"))

from sqlalchemy import create_engine, select, update, func
from sqlalchemy.dialects import postgresql
from sqlalchemy.dialects.postgresql.base import PGDialect
from sqlalchemy.dialects import registry
from sqlalchemy.orm import Session, sessionmaker
from sqlalchemy import types as sqltypes

from app.models.all_models import LoginLogModel, UserModel
from app.models.scene_workflow import EditorialScene

# --------------------------------------------------------------------------------------
# 1. the transport: one HTTP call == one statement == one implicit transaction
# --------------------------------------------------------------------------------------
LOG: list[tuple[str, list]] = []
STORE = {"users": [], "login_logs": [], "editorial_scenes": []}


def transport(sql: str, args: list) -> list[dict]:
    """Stands in for POST /v1/rdb/exec-pgsql {sql, parameters}. Returns rows as dicts."""
    LOG.append((sql, args))
    head = sql.lstrip().split(None, 1)[0].upper()
    low = sql.lower()
    if "pg_catalog.version()" in low or "select version()" in low:
        return [{"version": "PostgreSQL 17.11 on x86_64-pc-linux-gnu"}]
    if "current_schema" in low:
        return [{"current_schema": "public"}]
    if "current_schemas" in low:
        return [{"current_schemas": "{public}"}]
    if "standard_conforming_strings" in low:
        return [{"standard_conforming_strings": "on"}]
    if "transaction isolation" in low:
        return [{"transaction_isolation": "read committed"}]
    if "select 1" in low and "from" not in low:
        return [{"?column?": 1}]
    if head == "INSERT" and "login_logs" in sql:
        if os.environ.get("WFSQL"):
            print("  >>batch sql:", " ".join(sql.split())[:400])
        if "imp_sen" in sql:  # SQLAlchemy insertmanyvalues batch: 1 statement for N rows
            n = max(1, len(args) // 5)
            return [{"id": i + 1, "id__1": i + 1} for i in range(n)]
        return [{"id": str(len(STORE["login_logs"]) + 1)}]
    if head == "INSERT" and "editorial_scenes" in sql:
        return [{"id": str(len(STORE["editorial_scenes"]) + 1)}]
    if head == "UPDATE" and "editorial_scenes" in sql:
        # synthetic RETURNING 1: one row per affected row
        return [{"__wf_affected": "1"}] if args[-1] == 3 else []
    if head == "SELECT" and "FROM users" in sql:
        return [{
            "id": "u-1", "username": "Wendy", "email": None, "password_hash": "pbkdf2$h",
            "status": "active", "is_admin": "false", "role": "admin",
            "created_at": "2026-12-20 13:05:00", "updated_at": "2026-12-20 13:05:00.123456",
            "deleted_at": None,
        }]
    if head == "SELECT" and "editorial_scenes" in sql:
        return [{
            "id": "7", "phrase_key": "strong wind",
            "content": json.dumps({"phrase": "strong wind", "tip": "风"}, ensure_ascii=False),
            "search_text": "strong wind strong wind 强风 大风", "status": "draft", "revision": "3",
            "author_id": "u-1", "submitter_id": None, "reason": "", "published_version": "2",
            "updated_at": "2026-12-20 21:05:00+08",
        }]
    return []


# --------------------------------------------------------------------------------------
# 2. the DBAPI
# --------------------------------------------------------------------------------------
class Error(Exception):
    pass


class DatabaseError(Error):
    pass


class OperationalError(DatabaseError):
    pass


class IntegrityError(DatabaseError):
    pass


class ProgrammingError(DatabaseError):
    pass


class DataError(DatabaseError):
    pass


class InterfaceError(Error):
    pass


class NotSupportedError(DatabaseError):
    pass


BIND = re.compile(r"%\(([A-Za-z_][A-Za-z0-9_]*)\)s")
WRITE = re.compile(r"^\s*(UPDATE|DELETE)\b", re.IGNORECASE)
HAS_RETURNING = re.compile(r"\bRETURNING\b", re.IGNORECASE)


def jsonable(value):
    if isinstance(value, datetime):
        return value.isoformat()
    if isinstance(value, date):
        return value.isoformat()
    if isinstance(value, bool) or value is None or isinstance(value, (int, float, str)):
        return value
    if isinstance(value, dict):
        return json.dumps(value, ensure_ascii=False)
    if isinstance(value, (list, tuple)):
        return json.dumps(list(value), ensure_ascii=False)
    return str(value)


class Cursor:
    def __init__(self, conn):
        self.conn = conn
        self.description = None
        self._rows: list[dict] = []
        self._pos = 0
        self.rowcount = -1

    def execute(self, operation: str, parameters=None):
        sql = operation
        values = parameters or {}
        if isinstance(values, dict):
            args: list = []
            index: dict[str, int] = {}
            out: list[str] = []
            i = 0
            while i < len(sql):
                if sql[i] == "%":
                    if sql.startswith("%%", i):
                        out.append("%")
                        i += 2
                        continue
                    m = BIND.match(sql, i)
                    if not m:
                        raise ProgrammingError(f"bad placeholder near {sql[i - 15:i + 15]!r}")
                    name = m.group(1)
                    if name not in index:
                        args.append(jsonable(values[name]))
                        index[name] = len(args)
                    out.append("$%d" % index[name])
                    i = m.end()
                    continue
                out.append(sql[i])
                i += 1
            sql = "".join(out)
        else:
            args = [jsonable(v) for v in (values or ())]

        synthetic = False
        if WRITE.match(sql) and not HAS_RETURNING.search(sql):
            sql = sql.rstrip() + " RETURNING 1 AS __wf_affected"
            synthetic = True

        rows = transport(sql, args) or []
        self.conn.statements.append(sql)
        if synthetic:
            self.rowcount = len(rows)
            self.description = None
            self._rows = []
        elif rows:
            self.description = [(k, None, None, None, None, None, None) for k in rows[0].keys()]
            self._rows = rows
            self.rowcount = len(rows)
        else:
            self.description = None
            self._rows = []
            self.rowcount = 0 if sql.lstrip()[:6].upper() in ("UPDATE", "DELETE", "INSERT") else 0
        self._pos = 0
        return self

    def executemany(self, operation, seq_of_parameters):
        for parameters in seq_of_parameters:
            self.execute(operation, parameters)
        return self

    def fetchone(self):
        if self._pos >= len(self._rows):
            return None
        row = self._rows[self._pos]
        self._pos += 1
        return tuple(row.values())

    def fetchmany(self, size=None):
        size = size or 1
        chunk = self._rows[self._pos:self._pos + size]
        self._pos += len(chunk)
        return [tuple(r.values()) for r in chunk]

    def fetchall(self):
        chunk = self._rows[self._pos:]
        self._pos = len(self._rows)
        return [tuple(r.values()) for r in chunk]

    def close(self):
        pass


class Connection:
    def __init__(self):
        self.statements: list[str] = []

    def cursor(self):
        return Cursor(self)

    def commit(self):
        pass  # every statement already committed on its own

    def rollback(self):
        pass  # nothing to roll back; see the design doc "impact list"

    def close(self):
        pass


dbapi = types.ModuleType("cloudbase_execpgsql")
dbapi.apilevel = "2.0"
dbapi.threadsafety = 2
dbapi.paramstyle = "pyformat"
for _name, _cls in dict(
    Error=Error, DatabaseError=DatabaseError, OperationalError=OperationalError,
    IntegrityError=IntegrityError, ProgrammingError=ProgrammingError, DataError=DataError,
    InterfaceError=InterfaceError, NotSupportedError=NotSupportedError, Connection=Connection,
    Cursor=Cursor,
).items():
    setattr(dbapi, _name, _cls)


def connect(*args, **kwargs):
    return Connection()


dbapi.connect = connect


# --------------------------------------------------------------------------------------
# 3. the dialect
# --------------------------------------------------------------------------------------
class CloudBaseDateTime(sqltypes.DateTime):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, datetime):
                return value
            parsed = datetime.fromisoformat(value)
            if not self.timezone:
                return parsed.replace(tzinfo=None)
            # the gateway session runs with TimeZone=PRC; normalize to UTC so the API
            # keeps emitting UTC instants exactly like the SQLite path does today
            return parsed.astimezone(timezone.utc) if parsed.tzinfo else parsed.replace(tzinfo=timezone.utc)
        return process


class CloudBaseDate(sqltypes.Date):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, date) and not isinstance(value, datetime):
                return value
            return date.fromisoformat(value)
        return process


class CloudBaseBoolean(sqltypes.Boolean):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, bool):
                return value
            return str(value).strip().lower() in ("true", "t", "1", "yes", "y", "on")
        return process


class CloudBaseInteger(sqltypes.Integer):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, int):
                return value
            return int(str(value).strip())
        return process


class CloudBaseBigInteger(sqltypes.BigInteger):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, int):
                return value
            return int(str(value).strip())
        return process


class CloudBaseFloat(sqltypes.Float):
    def result_processor(self, dialect, coltype):
        def process(value):
            if value is None or isinstance(value, float):
                return value
            return float(str(value).strip())
        return process


class CloudBaseDialect(PGDialect):
    name = "postgresql"
    driver = "cloudbase"
    supports_statement_cache = True
    supports_native_json_deserialization = False
    render_bind_cast = True  # explicit ::TYPE casts (see compile_probe.py)
    _json_deserializer = staticmethod(
        lambda v: json.loads(v) if isinstance(v, (str, bytes)) else v
    )  # gateway returns json columns as text; tolerate both shapes

    colspecs = dict(PGDialect.colspecs)
    colspecs[sqltypes.DateTime] = CloudBaseDateTime
    colspecs[sqltypes.Date] = CloudBaseDate
    colspecs[sqltypes.Boolean] = CloudBaseBoolean
    colspecs[sqltypes.Integer] = CloudBaseInteger
    colspecs[sqltypes.BigInteger] = CloudBaseBigInteger
    colspecs[sqltypes.Float] = CloudBaseFloat

    @classmethod
    def import_dbapi(cls):
        return dbapi

    def create_connect_args(self, url):
        return [], {"url": url}


class CloudBaseDBAPIClone:
    """The module SQLAlchemy sees; keeps `paramstyle` etc. from our dbapi."""

    def __getattr__(self, item):
        return getattr(dbapi, item)


registry.register("postgresql.cloudbase", "dialect_probe", "CloudBaseDialect")


# --------------------------------------------------------------------------------------
# 4. exercise the real ORM paths
# --------------------------------------------------------------------------------------
engine = create_engine("postgresql+cloudbase://", creator=connect, future=True)
SessionLocal = sessionmaker(bind=engine, autoflush=False, autocommit=False, expire_on_commit=False)

with SessionLocal() as db:
    # (a) ORM insert with an autoincrement integer PK -> INSERT ... RETURNING id
    row = LoginLogModel(user_id="u-1", device_id="d-1", action="login", detail="100% 完成",
                        created_at=1796640000000)
    db.add(row)
    db.flush()
    print("lastrowid / pk   :", row.id)
    print("flush sql        :", LOG[-1][0][:110])
    print("flush params     :", LOG[-1][1])

    # (b) Core UPDATE + rowcount == 1 (optimistic lock) and == 0 (stale revision)
    hit = db.execute(update(EditorialScene).where(EditorialScene.id == 7, EditorialScene.revision == 3)
                     .values(revision=EditorialScene.revision + 1,
                             updated_at=datetime(2026, 12, 20, 13, 5)))
    print("rowcount hit     :", hit.rowcount, "| sql tail:", LOG[-1][0][-46:])
    stale = db.execute(update(EditorialScene).where(EditorialScene.id == 7, EditorialScene.revision == 4)
                       .values(revision=EditorialScene.revision + 1))
    print("rowcount stale   :", stale.rowcount)

    # (c) ORM query with like/contains + row with datetime/json conversion
    db.query(UserModel).filter(func.lower(UserModel.username) == "wendy").first()
    print("contains sql     :", " ".join(LOG[-1][0].split())[:160])
    user = db.scalars(select(UserModel).where(UserModel.username == "Wendy")).one()
    print("user.created_at  :", type(user.created_at).__name__, user.created_at)
    print("user.username    :", type(user.username).__name__, user.username)
    scene = db.scalars(select(EditorialScene).where(EditorialScene.status == "draft")).one()
    print("scene.content    :", type(scene.content).__name__, scene.content)
    print("scene.revision   :", type(scene.revision).__name__, scene.revision,
          "| published_version:", type(scene.published_version).__name__, scene.published_version)
    print("user.is_admin    :", type(user.is_admin).__name__, user.is_admin)
    print("login_log pk     :", type(row.id).__name__, row.id)
    print("scene.updated_at :", type(scene.updated_at).__name__, scene.updated_at, scene.updated_at.tzinfo)
    db.commit()

print("statements sent  :", len(LOG))

if os.environ.get("WFSQL"):
    for _i, (_sql, _args) in enumerate(LOG):
        print(f"  {_i:02d} | {' '.join(_sql.split())[:118]} | {_args}")

# (d) how many gateway round trips does a 3-row flush cost?
LOG.clear()
with SessionLocal() as db:
    db.add_all([LoginLogModel(user_id=f"u-{i}", device_id="d", action="login", detail="", created_at=1)
                for i in range(3)])
    db.flush()
    db.commit()
    print("3-row flush calls:", len(LOG), "|", [" ".join(s.split())[:70] for s, _ in LOG])

# (e) is render_bind_cast honoured? (explicit ::TYPE casts help PG infer parameter types)
_d = CloudBaseDialect()
print("render_bind_cast :", getattr(_d, "render_bind_cast", None),
      "| use_insertmanyvalues:", getattr(_d, "use_insertmanyvalues", None),
      "| insert_returning:", _d.insert_returning, "| update_returning:", _d.update_returning)
print("OK: dialect + DBAPI round trip through the real ORM works")
