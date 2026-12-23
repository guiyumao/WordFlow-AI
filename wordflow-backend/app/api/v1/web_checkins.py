"""Account-scoped daily check-ins backed by the existing cross-device sync records."""
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from fastapi import APIRouter, Depends, Query
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.api.deps import get_current_device, get_current_user
from app.core.exceptions import AppBusinessError
from app.database.session import get_db
from app.models.all_models import CheckinRecordModel, UserModel
from app.schemas.sync_schemas import CheckinSyncItem, SyncBatchRequest
from app.services import sync_service
from app.services.p14 import bridge

router = APIRouter(prefix="/checkins", tags=["Check-ins"])


def _today(tz: str):
    try:
        return datetime.now(ZoneInfo(tz)).date()
    except (ValueError, ZoneInfoNotFoundError) as e:
        raise AppBusinessError(42230, "无效时区，请检查设备时区设置。", 422) from e


def _summary(db: Session, user_id: str, day):
    date_keys = [(day - timedelta(days=i)).isoformat() for i in range(6, -1, -1)]
    checked = set(db.scalars(select(CheckinRecordModel.checkin_date).where(
        CheckinRecordModel.user_id == user_id, CheckinRecordModel.checkin_date.in_(date_keys)
    )))
    return {"code": 0, "message": "ok", "data": {
        "today": date_keys[-1], "checked_today": date_keys[-1] in checked,
        "days": [{"date": k, "checked": k in checked} for k in date_keys],
    }}


@router.get("")
def summary(tz: str = Query("UTC", min_length=1, max_length=80),
            user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    return _summary(db, user.id, _today(tz))


@router.post("/today")
def check_in(tz: str = Query("UTC", min_length=1, max_length=80),
             user: UserModel = Depends(get_current_user),
             device: str = Depends(get_current_device), db: Session = Depends(get_db)):
    day = _today(tz)
    key = day.isoformat()
    if db.get(CheckinRecordModel, (user.id, key)) is None:
        sync_service.apply_batch(db, user.id, device,
                                 SyncBatchRequest(checkins=[CheckinSyncItem(checkin_date=key)]))
    # Cross-module bridge (P14 analytics): same deterministic event_id as the sync path, so
    # the first check-in of a day produces exactly one event and a replay can backfill it.
    bridge.record_checkin(user.id, day=key, tz=tz)
    return _summary(db, user.id, day)
