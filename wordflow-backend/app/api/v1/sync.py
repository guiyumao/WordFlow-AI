import json
import time

from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from app.api.deps import get_current_device, get_current_user
from app.core.exceptions import AppBusinessError
from app.database.session import get_db
from app.models.all_models import SyncOperationModel, UserModel
from app.schemas.sync_schemas import SyncPushRequest
from app.services import sync_service

router = APIRouter(prefix="/sync", tags=["Multi-device Sync"])


@router.post("/push")
def push(
    req: SyncPushRequest,
    user: UserModel = Depends(get_current_user),
    device_id: str = Depends(get_current_device),
    db: Session = Depends(get_db),
):
    if req.operation_id:
        recorded = db.get(SyncOperationModel, req.operation_id)
        if recorded is not None:
            if recorded.user_id != user.id:
                raise AppBusinessError(40921, "同步操作编号已被其他账号占用。", 409)
            recorded_result = json.loads(recorded.result_json)
            # An operation_id replay skips apply_batch, so a first attempt whose P14 bridge
            # failed could never backfill. Idempotent compensation from the committed rows;
            # the response below stays exactly what was recorded.
            sync_service.rebridge_recorded(db, user.id, recorded_result)
            return {"code": 0, "message": "ok", "data": {**recorded_result, "replayed": True}}

    result = sync_service.apply_batch(db, user.id, device_id, req)
    if req.operation_id:
        db.add(SyncOperationModel(
            operation_id=req.operation_id, user_id=user.id, device_id=device_id,
            result_json=json.dumps({k: v for k, v in result.items() if k != "replayed"}, ensure_ascii=False),
            created_at=int(time.time() * 1000),
        ))
        db.commit()
    return {"code": 0, "message": "ok", "data": {**result, "replayed": False}}


@router.get("/pull")
def pull(
    cursor: int = Query(default=0, ge=0),
    limit: int = Query(default=200, ge=1, le=500),
    user: UserModel = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    payload = sync_service.pull_changes(db, user.id, cursor, limit)
    return {"code": 0, "message": "ok", "data": payload}


@router.get("/status")
def status(user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    return {"code": 0, "message": "ok", "data": sync_service.sync_status(db, user.id)}


@router.post("/bootstrap")
def bootstrap(
    cursor: int = Query(default=0, ge=0),
    limit: int = Query(default=500, ge=1, le=500),
    user: UserModel = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """New device bootstrap: replay the whole user-scoped change feed."""
    payload = sync_service.pull_changes(db, user.id, cursor, limit)
    payload["bootstrap"] = cursor == 0
    return {"code": 0, "message": "ok", "data": payload}
