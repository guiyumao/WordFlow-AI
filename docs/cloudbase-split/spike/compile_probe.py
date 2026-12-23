"""Offline probe: what exact SQL text/params would the CloudBase exec-pgsql DBAPI receive?

Run (no network, no DB, no writes to the product):
    .venv/Scripts/python.exe ..\\..\\docs\\cloudbase-split\\spike\\compile_probe.py

It compiles the real ORM statements used by WordFlow against the psycopg2 dialect
(paramstyle 'pyformat'), then applies the planned `%(name)s -> $n` rewriter so we can
check that positional parameters line up with the `$n` placeholders.
"""
from __future__ import annotations

import re
import sys
from datetime import datetime
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "wordflow-backend"))

from sqlalchemy import select, update, func, text, delete
from sqlalchemy.dialects import postgresql
from sqlalchemy.dialects.postgresql import insert as pg_insert

from app.models.all_models import (
    AuthSessionModel,
    LoginLogModel,
    UserModel,
    UserWordProgressModel,
    CheckinRecordModel,
    SyncChangeModel,
)
from app.models.scene_workflow import EditorialAudit, EditorialRelease, EditorialScene

DIALECT = postgresql.dialect()  # PGDialect_psycopg2, paramstyle='pyformat'
BIND = re.compile(r"%\(([A-Za-z_][A-Za-z0-9_]*)\)s")


def to_positional(sql: str, params: dict) -> tuple[str, list]:
    """%(name)s -> $n, and '%%' -> '%'. Returns the JSON parameter list for exec-pgsql."""
    out, args, index = [], [], {}
    i = 0
    while i < len(sql):
        ch = sql[i]
        if ch == "%":
            if sql.startswith("%%", i):
                out.append("%")
                i += 2
                continue
            m = BIND.match(sql, i)
            if not m:
                raise ValueError(f"unexpected % at {i}: {sql[i - 20:i + 20]!r}")
            name = m.group(1)
            if name not in index:
                args.append(params[name])
                index[name] = len(args)
            out.append("$%d" % index[name])
            i = m.end()
            continue
        out.append(ch)
        i += 1
    return "".join(out), args


def show(label: str, stmt, params: dict | None = None) -> None:
    compiled = stmt.compile(dialect=DIALECT)
    sql = str(compiled)
    values = dict(params or {})
    values.update(getattr(compiled, "params", {}) or {})
    positional_sql, args = to_positional(sql, values)
    print("=" * 100)
    print(f"[{label}]")
    print("pyformat :", " ".join(sql.split()))
    print("bindargs :", {k: type(v).__name__ for k, v in values.items()})
    print("exec-sql :", " ".join(positional_sql.split()))
    print("json args:", [repr(a)[:48] for a in args])
    for placeholder in set(re.findall(r"\$(\d+)", positional_sql)):
        assert int(placeholder) <= len(args), (label, positional_sql, args)


now = datetime(2026, 12, 20, 13, 5, 0)

# 1. login: username lookup with func.lower
show("SELECT users by lower(username)",
     select(UserModel).where(func.lower(UserModel.username) == "Wendy"))

# 2. ORM insert with defaults + RETURNING (primary key integer -> implicit returning)
show("INSERT login_logs RETURNING id", pg_insert(LoginLogModel.__table__).values(
    user_id="u1", device_id="d1", action="login", detail="", created_at=1796640000000))

# 3. checkin upsert (sync_service) - ON CONFLICT DO NOTHING + RETURNING
show("INSERT checkin ON CONFLICT DO NOTHING RETURNING",
     pg_insert(CheckinRecordModel.__table__).values(
         user_id="u1", checkin_date="2026-12-20", created_at=1796640000000, source_device="d1"
     ).on_conflict_do_nothing(index_elements=["user_id", "checkin_date"]).returning(
         CheckinRecordModel.checkin_date))

# 4. optimistic lock UPDATE (scene_workflow.reserve)
show("UPDATE editorial_scenes SET revision=revision+1 WHERE id/revision",
     update(EditorialScene).where(EditorialScene.id == 7, EditorialScene.revision == 3)
     .values(revision=EditorialScene.revision + 1, updated_at=now))

# 5. search / pagination (Admin list) - contains(autoescape=True) + LIKE
term = "strong wind"
show("SELECT editorial_scenes WHERE search_text.contains(term, autoescape=True)",
     select(EditorialScene).where(EditorialScene.search_text.contains(term, autoescape=True))
     .order_by(EditorialScene.updated_at.desc(), EditorialScene.id.desc()).limit(20).offset(0))

# 6. role update with with_for_update()
show("SELECT users WHERE id IN (...) ORDER BY id FOR UPDATE",
     select(UserModel).where(UserModel.id.in_(["a", "b"])).order_by(UserModel.id).with_for_update())

# 7. audit insert with timezone-aware DateTime
show("INSERT editorial_scene_audit (tz DateTime + JSON)",
     pg_insert(EditorialAudit.__table__).values(
         scene_id=7, action="publish", actor_id="u1", from_status="approved", to_status="published",
         from_version=2, to_version=3, revision=4, reason="", created_at=now))

# 8. release insert (JSON content)
show("INSERT editorial_releases (JSON)",
     pg_insert(EditorialRelease.__table__).values(
         scene_id=7, version=3, content={"phrase": "strong wind"}, search_text="strong wind x",
         publisher_id="u1", published_at=now, restored_from=None))

# 9. count subquery used by page()
sub = select(EditorialScene).where(EditorialScene.status == "draft")
show("SELECT count(*) FROM (subquery)", select(func.count()).select_from(sub.subquery()))

# 10. json.loads-ish text bind with unicode + percent sign
show("SELECT sync_changes by cursor",
     select(SyncChangeModel).where(SyncChangeModel.user_id == "u1",
                                   SyncChangeModel.seq > 12).order_by(SyncChangeModel.seq.asc()).limit(201))

# 11. bulk delete (account purge) - rowcount only
show("DELETE user_word_progress WHERE user_id", delete(UserWordProgressModel).where(
    UserWordProgressModel.user_id == "u1"))

# 12. statement with a literal percent (LIKE with escaped pattern) + unicode payload
show("SELECT with LIKE literal %",
     select(UserModel).where(UserModel.username.like("a%c_")))
show("INSERT with % and unicode in bound value",
     pg_insert(LoginLogModel.__table__).values(
         user_id="u1", device_id="", action="logout", detail="100% 完成", created_at=1796640000000))
show("SELECT text() with :named params",
     text("select pg_advisory_xact_lock(hashtext(:key))"), {"key": "wordflow-sync-u1"})
print("=" * 100)
print("OK: every $n placeholder resolved to a positional argument")
