"""Offline tests for T02 migration tooling.

No gateway call and no write to the live SQLite database: all fixtures build
throw-away SQLite files that act as source snapshot and fake target.
"""

from __future__ import annotations

import json
import re
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

# Tool modules are scripts, not an installed package; make flat imports work
# both under ``python -m pytest`` and when running tools/ directly.
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))

import pytest
from sqlalchemy import Column, Integer, MetaData, String, Table, create_engine, text
from sqlalchemy.engine import Engine

from cloudbase_common import (
    align_sequences,
    canonical_value,
    content_digest,
    count_rows,
    diff_plan,
    fetch_rows,
    load_tables,
    normalize_binds,
    row_digest,
    schema_fingerprint,
    sequence_is_aligned,
    sequence_state,
)

TABLES = load_tables()
BY_NAME = {table.name: table for table in TABLES}


def _insert(engine: Engine, table_name: str, **values) -> None:
    with engine.begin() as connection:
        connection.execute(BY_NAME[table_name].insert().values(**values))


@pytest.fixture
def fake_pair(tmp_path):
    """Source snapshot and target fake database with identical schema."""
    from alembic.config import Config
    from alembic.script import ScriptDirectory
    from pathlib import Path
    from app.database.base import Base

    source_path = tmp_path / "source.db"
    target_path = tmp_path / "target.db"
    source = create_engine(f"sqlite:///{source_path.as_posix()}", future=True)
    target = create_engine(f"sqlite:///{target_path.as_posix()}", future=True)
    Base.metadata.create_all(source)
    Base.metadata.create_all(target)
    head = ScriptDirectory.from_config(Config(str(Path(__file__).resolve().parents[1] / "alembic.ini"))).get_current_head()
    with target.begin() as connection:
        connection.execute(text("CREATE TABLE alembic_version (version_num VARCHAR(32) NOT NULL)"))
        connection.execute(text("INSERT INTO alembic_version(version_num) VALUES (:head)").bindparams(head=head))
    yield source, target, source_path, target_path
    source.dispose()
    target.dispose()


def _seed_sample(source: Engine) -> None:
    naive = datetime(2026, 12, 20, 15, 26, 52, 852000)
    _insert(source, "users", id="u-1", username="wendy", email="", password_hash="hash",
            status="active", is_admin=True, role="admin", created_at=naive, updated_at=naive)
    _insert(source, "login_logs", id=1, user_id="u-1", device_id="d-1", action="login",
            detail="", created_at=1766220412000)
    _insert(source, "login_logs", id=3, user_id="u-1", device_id="d-1", action="logout",
            detail="", created_at=1766220422000)
    _insert(source, "ai_response_cache", cache_key="k-1", task_type="scene",
            response_json='{"b": 2, "a": 1}', created_at=naive)
    _insert(source, "editorial_scenes", id=7, phrase_key="strong wind",
            content={"phrase": "strong wind", "choices": [1, 2]}, search_text="wind",
            status="published", revision=2, author_id="u-1", submitter_id=None,
            reason="", published_version=1, updated_at=naive)
    _insert(source, "editorial_releases", scene_id=7, version=1,
            content='{"choices": [1, 2], "phrase": "strong wind"}', search_text="wind",
            publisher_id="u-1", published_at=naive, restored_from=None)


def test_sqlite_to_sqlite_fake_target_row_counts(fake_pair):
    from cloudbase_data import migrate_data

    source, target, _, _ = fake_pair
    _seed_sample(source)
    result = migrate_data(source, target, apply=True)
    assert result["executed"] is True
    assert result["total_rows_planned"] == 6
    assert result["missing_target_tables"] == []
    source_counts = count_rows(source, [table.name for table in TABLES])
    target_counts = count_rows(target, [table.name for table in TABLES])
    assert source_counts == target_counts
    assert target_counts["login_logs"] == 2
    assert target_counts["editorial_scenes"] == 1


def test_canonical_hash_covers_empty_null_bool_millis_and_json_shapes():
    assert canonical_value("") == ""
    assert canonical_value(None) is None
    assert canonical_value(True) == "1"
    assert canonical_value(0) == "0"
    assert canonical_value("5.0") == "5.0"

    naive = datetime(2026, 1, 2, 3, 4, 5, 123000)
    aware_utc = naive.replace(tzinfo=timezone.utc)
    aware_prc = naive.replace(tzinfo=timezone(timedelta(hours=8)))
    assert canonical_value(naive) == canonical_value(aware_utc) == "2026-01-02T03:04:05.123000+00:00"
    assert canonical_value(aware_prc) == "2026-01-01T19:04:05.123000+00:00"

    as_dict = canonical_value({"b": 2, "a": [1, True]})
    as_text = canonical_value('{"a": [1, true], "b": 2}')
    assert as_dict == as_text

    first = {"id": "x", "flag": True, "value": None, "detail": "", "payload": '{"a": 1, "b": 2}'}
    second = {"id": "x", "flag": 1, "value": None, "detail": "", "payload": {"b": 2, "a": 1}}
    assert row_digest(first) == row_digest(second)
    assert content_digest([first, second]) == content_digest([second, first])
    changed = dict(second, flag=False)
    assert content_digest([first, changed]) != content_digest([first, second])


def test_sequence_alignment_is_idempotent(fake_pair):
    _, target, _, _ = fake_pair
    metadata = MetaData()
    probe = Table(
        "seq_probe", metadata,
        Column("id", Integer, primary_key=True, autoincrement=True),
        sqlite_autoincrement=True,
    )
    metadata.create_all(target)
    with target.begin() as connection:
        connection.execute(probe.insert().values([{"id": 1}, {"id": 3}]))
        connection.execute(text("UPDATE sqlite_sequence SET seq=1 WHERE name='seq_probe'"))

    state = sequence_state(target, "seq_probe", "id")
    assert state["available"] is True and state["last_value"] == 1
    assert sequence_is_aligned(state, 3) is False

    result = align_sequences(target, apply=True, tables=[probe])
    assert result["sequences"][0]["aligned"] is True
    assert sequence_state(target, "seq_probe", "id")["last_value"] == 3
    align_sequences(target, apply=True, tables=[probe])
    assert sequence_state(target, "seq_probe", "id")["last_value"] == 3
    assert sequence_is_aligned({"available": True, "last_value": 1, "is_called": False}, 0) is True


def test_diff_detection_counts_and_content(fake_pair):
    from cloudbase_data import migrate_data

    source, target, _, _ = fake_pair
    _seed_sample(source)
    migrate_data(source, target, apply=True)
    with target.begin() as connection:
        connection.execute(text("UPDATE login_logs SET detail='tampered' WHERE id=3"))

    source_counts = count_rows(source, [table.name for table in TABLES])
    target_counts = count_rows(target, [table.name for table in TABLES])
    assert source_counts == target_counts
    plan = diff_plan(source_counts, target_counts)
    assert all(item["action"] == "skip" for item in plan)

    source_hash = content_digest(fetch_rows(source, BY_NAME["login_logs"]))
    target_hash = content_digest(fetch_rows(target, BY_NAME["login_logs"]))
    assert source_hash != target_hash
    assert diff_plan(source_counts, None)[0]["action"] == "unknown"


def test_second_run_changes_zero_rows(fake_pair):
    from cloudbase_data import migrate_data

    source, target, _, _ = fake_pair
    _seed_sample(source)
    first = migrate_data(source, target, apply=True)
    assert any(item.get("changed_rows", 0) > 0 for item in first["tables"])

    before = {table.name: content_digest(fetch_rows(target, table)) for table in TABLES}
    second = migrate_data(source, target, apply=True)
    assert all(item.get("changed_rows", 0) == 0 for item in second["tables"])
    after = {table.name: content_digest(fetch_rows(target, table)) for table in TABLES}
    assert before == after
    assert count_rows(source, [table.name for table in TABLES]) == count_rows(
        target, [table.name for table in TABLES]
    )


def test_naive_datetime_is_normalized_to_utc_on_bind():
    scene = BY_NAME["editorial_scenes"]
    naive = datetime(2026, 12, 20, 15, 26, 52, 852000)
    aware = naive.replace(tzinfo=timezone(timedelta(hours=8)))
    row = {"updated_at": naive, "content": {"a": 1}, "reason": None}
    fixed = normalize_binds(scene, row)
    assert fixed["updated_at"].tzinfo == timezone.utc
    assert fixed["updated_at"] == naive.replace(tzinfo=timezone.utc)
    assert normalize_binds(scene, {"updated_at": aware})["updated_at"] == (
        naive - timedelta(hours=8)
    ).replace(tzinfo=timezone.utc)
    # Non-timezone columns are passed through untouched.
    assert normalize_binds(BY_NAME["users"], {"created_at": naive})["created_at"] == naive


def test_schema_fingerprint_detects_missing_column_and_missing_table(fake_pair):
    _, target, _, _ = fake_pair
    fingerprint = schema_fingerprint(target)
    assert fingerprint.diffs == []

    metadata = MetaData()
    expected = Table("users", metadata, Column("id", String(36), primary_key=True),
                     Column("role", String(20)))
    partial = create_engine("sqlite://")
    Table("users", MetaData(), Column("id", String(36), primary_key=True)).create(partial)
    diffs = schema_fingerprint(partial, tables=[expected]).diffs
    assert any("role" in item for item in diffs)
    assert any("缺少表" in item for item in schema_fingerprint(partial, tables=TABLES).diffs)
    partial.dispose()


def test_verify_passes_and_reports_are_sanitized(fake_pair, monkeypatch, tmp_path):
    import cloudbase_common
    from cloudbase_verify import verify_target
    from cloudbase_common import write_report

    # Keep test-generated reports out of the repository's evidence folder.
    monkeypatch.setattr(cloudbase_common, "REPORTS_DIR", tmp_path / "reports")

    source, target, source_path, _ = fake_pair
    from cloudbase_common import make_source_engine

    _seed_sample(source)
    from cloudbase_data import migrate_data

    migrate_data(source, target, apply=True)
    source_engine = make_source_engine(source_path)
    try:
        report = verify_target(target, source_engine=source_engine, source_label=source_path.name)
    finally:
        source_engine.dispose()
    assert report["status"] == "PASS", report["errors"]
    assert report["checks"]["permissions"]["applicable"] is False
    serialized = json.dumps(report, ensure_ascii=False, default=str)
    assert not re.search(r"ak-[A-Za-z0-9]{10,}|Bearer\s+[A-Za-z0-9._-]{20,}", serialized)
    assert "password_hash" not in serialized
    assert "refresh_token_hash" not in serialized
    paths = write_report("verify-test", report)
    assert paths["json"].endswith(".json") and paths["markdown"].endswith(".md")


def test_verify_fails_on_content_tampering(fake_pair):
    from cloudbase_verify import verify_target

    source, target, source_path, _ = fake_pair
    from cloudbase_common import make_source_engine

    _seed_sample(source)
    from cloudbase_data import migrate_data

    migrate_data(source, target, apply=True)
    with target.begin() as connection:
        connection.execute(text("DELETE FROM login_logs WHERE id=3"))
    source_engine = make_source_engine(source_path)
    try:
        report = verify_target(target, source_engine=source_engine, source_label=source_path.name)
    finally:
        source_engine.dispose()
    assert report["status"] == "FAIL"
    assert any("login_logs" in item for item in report["errors"])
