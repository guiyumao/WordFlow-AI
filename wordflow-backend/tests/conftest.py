import os
from pathlib import Path
from tempfile import TemporaryDirectory


# Tests use a new database and never make calls to the user's configured AI provider.
# Set WF_TEST_DATABASE_URL to run the same suite against a real, disposable PostgreSQL
# database (LAN/production verification); otherwise a throw-away SQLite file is used.
_pg_url = (
    os.environ.get("WF_TEST_DATABASE_URL", "").strip()
    or os.environ.get("CLOUDBASE_TEST_DATABASE_URL", "").strip()
)
if _pg_url:
    os.environ["DATABASE_URL"] = _pg_url
    _workspace = None
else:
    _workspace = TemporaryDirectory(prefix="wordflow-tests-")
    os.environ["DATABASE_URL"] = "sqlite:///" + (Path(_workspace.name) / "acceptance.db").as_posix()
# P14 analytics keeps its own SQLite store (events.sqlite). Point it at a throw-away
# directory so no test run touches the workspace p14_data/ folder; tests/test_p14.py still
# monkeypatches settings.p14_data_dir per test, which takes precedence over this default.
_p14_workspace = TemporaryDirectory(prefix="wordflow-p14-tests-")
os.environ["P14_DATA_DIR"] = str(Path(_p14_workspace.name) / "p14_data")
os.environ["LLM_WINDOWS_KEY"] = "false"
os.environ["LLM_API_KEY"] = ""
os.environ["CLIENT_TOKEN"] = ""


def pytest_sessionstart(session):
    """PostgreSQL runs must start from a known schema and a clean data set.

    The disposable test database keeps rows between runs otherwise, and fixed test usernames
    (claim_user, race...) would collide with leftovers from the previous execution.
    """
    if not _pg_url:
        return
    from app.database.session import data_backend_name

    # A CloudBase target is the migrated production dataset: never TRUNCATE it.
    # Cloud tests there use qa_* fixtures and delete their own rows.
    if data_backend_name() == "cloudbase":
        return

    from alembic import command
    from alembic.config import Config
    from sqlalchemy import text

    from app.database.session import engine

    root = Path(__file__).resolve().parents[1]
    command.upgrade(Config(str(root / "alembic.ini")), "head")
    with engine.begin() as conn:
        tables = conn.execute(
            text(
                "select tablename from pg_tables where schemaname='public' "
                "and tablename <> 'alembic_version'"
            )
        ).scalars().all()
        if tables:
            quoted = ", ".join('"' + t + '"' for t in tables)
            conn.execute(text(f"truncate table {quoted} restart identity cascade"))


def pytest_sessionfinish():
    from app.database.session import engine

    engine.dispose()
    if _workspace is not None:
        _workspace.cleanup()
    _p14_workspace.cleanup()
