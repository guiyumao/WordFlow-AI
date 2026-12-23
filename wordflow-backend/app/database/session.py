from collections.abc import Generator

from sqlalchemy import create_engine, event
from sqlalchemy.orm import Session, sessionmaker

from app.core.config import settings

is_sqlite = settings.database_url.startswith("sqlite")
is_cloudbase = settings.database_url.startswith("postgresql+cloudbase")
if is_cloudbase:
    # Register the dialect before create_engine() resolves the URL scheme.
    import app.database.cloudbase  # noqa: F401

if is_cloudbase and not settings.cloudbase_api_key.strip():
    raise RuntimeError(
        "云模式需要 CLOUDBASE_API_KEY 环境变量，请在 wordflow-backend/.env 中配置服务端 API Key。"
    )

connect_args = {"check_same_thread": False} if is_sqlite else {}
engine_kwargs = {"connect_args": connect_args, "future": True}
if is_cloudbase:
    # CloudBase "connections" are HTTP clients; pre-ping would waste a round trip.
    engine_kwargs.update(
        pool_pre_ping=False,
        pool_size=settings.db_pool_size,
        max_overflow=settings.db_max_overflow,
        pool_recycle=settings.db_pool_recycle_sec,
    )
elif not is_sqlite:
    # PostgreSQL TCP: bounded pool plus pre-ping so a restarted database is detected
    # before a request borrows a dead connection.
    engine_kwargs.update(
        pool_pre_ping=True,
        pool_size=settings.db_pool_size,
        max_overflow=settings.db_max_overflow,
        pool_recycle=settings.db_pool_recycle_sec,
    )

engine = create_engine(settings.database_url, **engine_kwargs)

if is_sqlite:
    @event.listens_for(engine, "connect")
    def _set_sqlite_pragma(dbapi_connection, _connection_record):
        cursor = dbapi_connection.cursor()
        cursor.execute("PRAGMA journal_mode=WAL;")
        cursor.execute("PRAGMA foreign_keys=ON;")
        cursor.close()

SessionLocal = sessionmaker(bind=engine, autoflush=False, autocommit=False, expire_on_commit=False)


def data_backend_name() -> str:
    if is_cloudbase:
        return "cloudbase"
    if is_sqlite:
        return "sqlite"
    return "postgresql"


def get_db() -> Generator[Session, None, None]:
    db = SessionLocal()
    try:
        yield db
    finally:
        db.close()
