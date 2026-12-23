from fastapi import APIRouter, Depends
from sqlalchemy import text
from sqlalchemy.orm import Session

from app.core.config import settings
from app.database.session import data_backend_name, get_db

router = APIRouter()


def _db_ok(db: Session) -> bool:
    try:
        db.execute(text("SELECT 1"))
        return True
    except Exception:
        return False


@router.get("/health")
def health_check(db: Session = Depends(get_db)):
    db_ok = _db_ok(db)
    data = {"status": "healthy" if db_ok else "degraded", "db_ok": db_ok, "app_version": settings.app_version}
    if not settings.is_production:
        data.update({
            "llm_configured": bool(settings.llm_api_key.strip()),
            "llm_model": settings.llm_model,
            "app_env": settings.app_env,
            "data_backend": data_backend_name(),
            "driver": db.get_bind().dialect.driver,
        })
    return {"code": 0, "message": "ok", "data": data}


@router.get("/health/live")
def health_live():
    """Process liveness only: no dependency access, so a database outage keeps it green."""
    return {"code": 0, "message": "ok", "data": {"status": "alive", "app_version": settings.app_version}}


@router.get("/health/ready")
def health_ready(db: Session = Depends(get_db)):
    """Readiness: required dependencies (database) must answer."""
    db_ok = _db_ok(db)
    data = {"status": "ready" if db_ok else "not_ready", "db_ok": db_ok, "app_version": settings.app_version}
    if not settings.is_production:
        data.update({
            "database": db.get_bind().dialect.name,
            "data_backend": data_backend_name(),
            "driver": db.get_bind().dialect.driver,
            "llm_configured": bool(settings.llm_api_key.strip()),
        })
    return {"code": 0 if db_ok else 50300, "message": "ok" if db_ok else "database unavailable", "data": data}


@router.get("/settings")
def get_server_settings():
    data = {"app_version": settings.app_version, "auth_required": True}
    if not settings.is_production:
        data.update({
            "llm_provider": settings.llm_provider,
            "llm_model": settings.llm_model,
            "llm_configured": bool(settings.llm_api_key.strip()),
        })
    return {"code": 0, "message": "ok", "data": data}
