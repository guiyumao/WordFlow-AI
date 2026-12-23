"""Offline tests for the CloudBase SQLAlchemy dialect/DBAPI adapter."""

from __future__ import annotations

import json
from datetime import datetime, timezone

import pytest
from sqlalchemy import create_engine, func, select, text, update
from sqlalchemy.dialects import registry
from sqlalchemy.orm import Session, sessionmaker

from app.database.cloudbase import dbapi
from app.models.all_models import LoginLogModel, UserModel
from app.models.scene_workflow import EditorialScene

registry.register("postgresql.cloudbase", "app.database.cloudbase.dialect", "CloudBaseDialect")


class FakeTransport:
    def __init__(self, rows=None, error=None):
        self.rows = rows or []
        self.error = error
        self.calls: list[tuple[str, list]] = []

    def __call__(self, sql, args):
        self.calls.append((sql, args))
        if self.error:
            raise self.error
        low = sql.lower()
        if "pg_catalog.version()" in low or "select version()" in low:
            return [{"version": "PostgreSQL 17.11 on x86_64-pc-linux-gnu"}]
        if "current_schema" in low:
            return [{"current_schema": "public"}]
        if "standard_conforming_strings" in low:
            return [{"standard_conforming_strings": "on"}]
        if "transaction isolation" in low:
            return [{"transaction_isolation": "read committed"}]
        return self.rows


def make_engine(transport):
    return create_engine(
        "postgresql+cloudbase://test-env",
        creator=lambda: dbapi.connect(
            env_id="test-env", api_key="offline", transport=transport
        ),
        future=True,
    )


def test_rewrite_bindparams_named_and_percent():
    sql, args = dbapi.rewrite_bindparams(
        "SELECT * FROM users WHERE name LIKE '%%' || %(name)s || '%%' AND id=%(id)s",
        {"name": "bank", "id": "u-1"},
    )
    assert sql == "SELECT * FROM users WHERE name LIKE '%' || $1 || '%' AND id=$2"
    assert args == ["bank", "u-1"]


def test_rewrite_reuses_named_parameter():
    sql, args = dbapi.rewrite_bindparams("SELECT %(x)s, %(x)s", {"x": 1})
    assert sql == "SELECT $1, $1" and args == [1]


def test_update_rowcount_synthetic_returning():
    transport = FakeTransport([{"__wf_affected": "1"}])
    cursor = dbapi.connect("test-env", "offline", transport=transport).cursor()
    cursor.execute("UPDATE editorial_scenes SET revision=4 WHERE id=%(id)s AND revision=%(rev)s", {"id": 7, "rev": 3})
    assert cursor.rowcount == 1
    assert "RETURNING 1 AS __wf_affected" in transport.calls[0][0]
    assert cursor.fetchall() == []


def test_update_rowcount_zero():
    cursor = dbapi.connect("test-env", "offline", transport=FakeTransport([])).cursor()
    cursor.execute("UPDATE editorial_scenes SET revision=4 WHERE id=7 AND revision=3")
    assert cursor.rowcount == 0


def test_insert_returning_pk_and_type_coercion():
    transport = FakeTransport([{"id": "14"}])
    engine = make_engine(transport)
    with Session(engine) as db:
        row = LoginLogModel(user_id="u-1", device_id="d-1", action="login", detail="", created_at=1)
        db.add(row)
        db.flush()
        assert row.id == 14
        assert "RETURNING" in transport.calls[-1][0]
        db.commit()


def test_bool_and_naive_datetime():
    transport = FakeTransport([{
        "id": "u-1", "username": "Wendy", "email": None,
        "password_hash": "h", "status": "active", "role": "admin",
        "is_admin": "false", "created_at": "2026-12-20 20:05:00+08",
        "updated_at": "2026-12-20 20:05:00+08", "deleted_at": None,
    }])
    engine = make_engine(transport)
    with Session(engine) as db:
        user = db.scalars(select(UserModel)).one()
        assert user.is_admin is False
        # UserModel.created_at is a naive DateTime column: keep wall-clock time, drop tz suffix.
        assert user.created_at == datetime(2026, 12, 20, 20, 5)


def test_aware_datetime_normalized_to_utc():
    transport = FakeTransport([{
        "id": "7", "phrase_key": "strong wind", "content": json.dumps({"phrase": "strong wind"}),
        "search_text": "", "status": "draft", "revision": "3", "author_id": "u-1",
        "submitter_id": None, "reason": "", "published_version": None,
        "updated_at": "2026-12-20 20:05:00+08",
    }])
    engine = make_engine(transport)
    with Session(engine) as db:
        scene = db.scalars(select(EditorialScene)).one()
        # EditorialScene.updated_at is DateTime(timezone=True): normalize +08 to UTC.
        assert scene.updated_at == datetime(2026, 12, 20, 12, 5, tzinfo=timezone.utc)


def test_json_column_text_is_deserialized():
    transport = FakeTransport([{
        "id": "7", "phrase_key": "strong wind", "content": json.dumps({"phrase": "strong wind"}),
        "search_text": "", "status": "draft", "revision": "3", "author_id": "u-1",
        "submitter_id": None, "reason": "", "published_version": None,
        "updated_at": "2026-12-20 20:05:00+08",
    }])
    engine = make_engine(transport)
    with Session(engine) as db:
        scene = db.scalars(select(EditorialScene)).one()
        assert scene.content == {"phrase": "strong wind"}
        assert scene.revision == 3


def test_integrity_error_mapping():
    class Payload(Exception):
        pass

    def transport(sql, args):
        exc = dbapi.IntegrityError("duplicate key value violates unique constraint")
        exc.sqlstate = "23505"
        raise exc

    cursor = dbapi.connect("test-env", "offline", transport=transport).cursor()
    with pytest.raises(dbapi.IntegrityError):
        cursor.execute("INSERT INTO users (id) VALUES ('u-1')")


def test_readonly_retry_and_write_no_retry():
    attempts = {"n": 0}

    def transport(sql, args):
        attempts["n"] += 1
        raise dbapi.GatewayError("temporary")

    conn = dbapi.connect("test-env", "offline", transport=transport, read_retries=2)
    with pytest.raises(dbapi.OperationalError):
        conn.cursor().execute("SELECT 1")
    assert attempts["n"] == 3

    attempts["n"] = 0
    with pytest.raises(dbapi.OperationalError):
        conn.cursor().execute("INSERT INTO users (id) VALUES ('x')")
    assert attempts["n"] == 1


def test_missing_api_key_fails_fast():
    with pytest.raises(dbapi.InterfaceError):
        dbapi.connect("test-env", "")


def test_empty_select_keeps_description_for_alembic_introspection():
    """A zero-row SELECT must remain a result set so ORM scalars()/has_table work."""
    transport = FakeTransport([])
    engine = make_engine(transport)
    with engine.connect() as connection:
        assert connection.execute(text("SELECT 1")).scalars().all() == []
    cursor = dbapi.connect("test-env", "offline", transport=FakeTransport([])).cursor()
    cursor.execute("SELECT tablename FROM pg_catalog.pg_tables WHERE schemaname='public'")
    assert cursor.description is not None
    assert cursor.fetchall() == []


def test_health_fields_default_sqlite(monkeypatch):
    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    from app.api.v1 import health as health_mod
    from app.database.session import get_db

    # Drive the route through a real request so Depends(get_db) resolves to a Session.
    # Isolate the global backend flag: .env may currently point at CloudBase.
    monkeypatch.setattr(health_mod, "data_backend_name", lambda: "sqlite")

    test_engine = create_engine("sqlite://")
    TestingSessionLocal = sessionmaker(bind=test_engine, autoflush=False, expire_on_commit=False)

    def override_get_db():
        with TestingSessionLocal() as db:
            yield db

    app = FastAPI()
    app.include_router(health_mod.router)
    app.dependency_overrides[get_db] = override_get_db

    resp = TestClient(app).get("/health/ready")
    assert resp.status_code == 200
    data = resp.json()["data"]
    assert data["database"] == "sqlite"
    assert data["data_backend"] == "sqlite"
    assert data["driver"] in ("pysqlite", "sqlite")
