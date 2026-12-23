"""Test unversioned database recovery in separate disposable app processes."""
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
PROGRAM = r"""
from alembic import command
from alembic.config import Config
from fastapi.testclient import TestClient
from sqlalchemy import inspect, text
from app.main import app
from app.database.session import engine
import sys

revision, partial = sys.argv[1:]
config = Config("alembic.ini")
with engine.begin() as c:
    config.attributes["connection"] = c
    command.upgrade(config, revision)
    c.execute(text("DELETE FROM alembic_version"))
    if partial == "editorial":
        c.execute(text("DROP TABLE editorial_scene_audit"))
    if partial == "practice":
        c.execute(text("ALTER TABLE scene_practice_events DROP COLUMN second_independent"))

try:
    with TestClient(app) as client:
        assert partial == "no", "partial database must be rejected"
        assert client.get("/api/v1/health").status_code == 200
except RuntimeError as error:
    expected = {"editorial": "Incomplete unversioned WordFlow scene schema",
                "practice": "Incomplete unversioned WordFlow scene practice schema"}
    if partial not in expected or expected[partial] not in str(error):
        raise
else:
    with engine.connect() as c:
        assert c.execute(text("SELECT version_num FROM alembic_version")).scalar_one() == "0010"
        assert {"editorial_scenes", "editorial_releases", "editorial_scene_audit", "scene_practice_events"} <= set(inspect(c).get_table_names())
"""


class TestSchemaRecovery(unittest.TestCase):
    def run_case(self, revision, partial="no"):
        with tempfile.TemporaryDirectory(prefix="wordflow-schema-check-") as scratch:
            env = dict(os.environ, DATABASE_URL=f"sqlite:///{scratch}/test.db", LLM_API_KEY="",
                       LLM_WINDOWS_KEY="false", CLIENT_TOKEN="", CLIENT_TOKEN_REQUIRED="false",
                       APP_ENV="development")
            result = subprocess.run([sys.executable, "-c", PROGRAM, revision, partial],
                                    cwd=ROOT, env=env, text=True, capture_output=True, timeout=35)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_recover_prior_multiuser_revision(self):
        for revision in ("0004", "0005", "0006", "0007"):
            with self.subTest(revision=revision):
                self.run_case(revision)

    def test_recover_complete_scene_schema(self):
        self.run_case("0008")

    def test_reject_partial_scene_schema(self):
        self.run_case("0008", "editorial")

    def test_recover_complete_practice_schema(self):
        self.run_case("0009")

    def test_reject_partial_practice_schema(self):
        self.run_case("0009", "practice")
