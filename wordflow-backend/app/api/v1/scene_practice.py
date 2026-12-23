import time
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel, ConfigDict, Field, StrictBool, StringConstraints
from sqlalchemy import func, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.api.deps import get_current_device, get_current_user
from app.core.exceptions import AppBusinessError
from app.database.session import get_db
from app.models.all_models import UserDeviceModel, UserModel
from app.models.scene_practice import ScenePracticeModel as Event
from app.services.p14 import bridge

router = APIRouter(prefix="/scene-practice", tags=["Scene Practice History"])
Label = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=128)]


class PracticeInput(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: UUID
    scene_key: Label
    target: Label
    phrase: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=160)]
    first_independent: StrictBool
    second_independent: StrictBool
    completed_at: int = Field(strict=True, gt=0)


def serialize(row: Event):
    return {**{k: getattr(row, k) for k in PracticeInput.model_fields}, "platform": row.platform}


@router.post("")
def save_practice(
    req: PracticeInput,
    user: UserModel = Depends(get_current_user),
    device_id: str = Depends(get_current_device),
    db: Session = Depends(get_db),
):
    values = req.model_dump(mode="json")
    pk = (user.id, values["id"])
    row = db.get(Event, pk)
    if row is None:
        if req.completed_at > int(time.time() * 1000) + 86_400_000:
            raise AppBusinessError(40091, "设备时间不正确，暂不能同步这条记录。", 400)
        platform = db.scalar(select(UserDeviceModel.platform).where(
            UserDeviceModel.user_id == user.id, UserDeviceModel.device_id == device_id
        ))
        row = Event(user_id=user.id, platform=platform if platform in {"web", "android"} else "other", **values)
        db.add(row)
        try:
            db.commit()
        except IntegrityError:
            db.rollback()
            row = db.get(Event, pk)
            if row is None:
                raise
    data = serialize(row)
    if any(data[k] != v for k, v in values.items()):
        raise AppBusinessError(40991, "同一练习编号不能覆盖已保存记录。", 409)
    # Cross-module bridge (P14 analytics): only reached once the row is committed and
    # consistent. Deterministic event ids make a replayed practice a duplicate, not a double count.
    bridge.record_scene_practice(
        user.id, practice_id=str(values["id"]), scene_key=str(values["scene_key"]),
        target=str(values["target"]), phrase=str(values["phrase"]),
        first_independent=bool(values["first_independent"]),
        second_independent=bool(values["second_independent"]),
        completed_at_ms=int(values["completed_at"]),
    )
    return {"code": 0, "message": "ok", "data": data}


@router.get("")
def recent_practice(
    limit: int = Query(20, ge=1, le=100),
    offset: int = Query(0, ge=0, le=10000),
    user: UserModel = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    scope = Event.user_id == user.id
    total = db.scalar(select(func.count()).select_from(Event).where(scope))
    rows = db.scalars(select(Event).where(scope).order_by(Event.completed_at.desc(), Event.id.desc())
                      .offset(offset).limit(limit)).all()
    return {"code": 0, "message": "ok", "data": {"items": [serialize(r) for r in rows], "total": total}}
