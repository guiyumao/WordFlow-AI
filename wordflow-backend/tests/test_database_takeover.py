from importlib import import_module
from pathlib import Path

import pytest
from alembic import command
from alembic.config import Config
from fastapi.testclient import TestClient
from sqlalchemy import create_engine


@pytest.mark.parametrize("revision", ["0001", "head", "unknown"])
def test_unversioned_database_takeover_is_precise(tmp_path, monkeypatch, revision):
    main = import_module("app.main")
    engine = create_engine("sqlite:///" + (tmp_path / "takeover.db").as_posix())
    monkeypatch.setattr(main, "engine", engine)
    config = Config(str(Path(main.__file__).resolve().parents[1] / "alembic.ini"))
    try:
        with engine.begin() as db:
            config.attributes["connection"] = db
            command.upgrade(config, "head" if revision == "unknown" else revision)
            db.exec_driver_sql("DROP TABLE alembic_version")
            db.exec_driver_sql(
                "INSERT INTO ai_response_cache (cache_key, task_type, response_json, created_at) "
                "VALUES ('preserved', 'fixture', '{}', '2026-12-08 00:00:00')"
            )
            if revision == "unknown":
                db.exec_driver_sql("ALTER TABLE review_log ADD COLUMN extra_field INTEGER")

        if revision == "unknown":
            with pytest.raises(RuntimeError, match="Unrecognized unversioned"):
                with TestClient(main.app):
                    pass
        else:
            for _ in range(2):
                with TestClient(main.app) as client:
                    assert client.get("/api/v1/health").json()["data"]["db_ok"] is True
        with engine.connect() as db:
            assert db.exec_driver_sql("SELECT cache_key FROM ai_response_cache").scalar_one() == "preserved"
            if revision == "unknown":
                assert db.exec_driver_sql(
                    "SELECT count(*) FROM sqlite_master WHERE name = 'alembic_version'"
                ).scalar_one() == 0
            else:
                from alembic.script import ScriptDirectory

                head = ScriptDirectory.from_config(config).get_current_head()
                assert db.exec_driver_sql(
                    "SELECT version_num FROM alembic_version").scalar_one() == head
                columns = [row[1] for row in db.exec_driver_sql("PRAGMA table_info(review_log)")]
                assert columns.count("voided_at") == 1
                evidence_columns = [row[1] for row in db.exec_driver_sql(
                    "PRAGMA table_info(mastery_evidence)")]
                assert "attempt_id" in evidence_columns
                assert "answered_at" in evidence_columns
    finally:
        engine.dispose()
