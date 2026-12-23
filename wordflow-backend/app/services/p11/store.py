"""P11 persistence without schema changes.

P11 state is stored as append-only rows in the existing ``sync_changes`` change
ledger under the ``p11_*`` entity-type namespace. Each ``put`` appends a new
version; ``delete`` appends a tombstone. Folding a user's rows in ``seq`` order
yields the current state. This keeps the CloudBase 0009 schema gate, the
migration baseline and ``verify`` untouched; a later migration can move these
entities into dedicated tables without changing the HTTP contract.
"""
from __future__ import annotations

import json
import time
from typing import Any

from sqlalchemy.orm import Session

from app.models.all_models import SyncChangeModel

KIND_SETTINGS = "p11_settings"
KIND_PLAN = "p11_plan"
KIND_DRILL = "p11_drill"
KIND_COACH = "p11_coach"
KIND_REQUEST = "p11_req"


def now_ms() -> int:
    return int(time.time() * 1000)


def _rows(db: Session, user_id: str, kind: str) -> list[SyncChangeModel]:
    return (
        db.query(SyncChangeModel)
        .filter(SyncChangeModel.user_id == user_id, SyncChangeModel.entity_type == kind)
        .order_by(SyncChangeModel.seq.asc())
        .all()
    )


def _decode(row: SyncChangeModel) -> dict[str, Any]:
    try:
        payload = json.loads(row.payload_json or "{}")
        if not isinstance(payload, dict):
            payload = {}
    except ValueError:
        payload = {}
    payload = dict(payload)
    payload["_version"] = int(row.version)
    payload["_seq"] = int(row.seq)
    payload["_created_at"] = int(row.created_at or 0)
    return payload


def fold(rows: list[SyncChangeModel]) -> dict[str, dict[str, Any]]:
    state: dict[str, dict[str, Any]] = {}
    for row in rows:
        if row.operation == "delete":
            state.pop(row.entity_id, None)
            continue
        state[row.entity_id] = _decode(row)
    return state


def latest_map(db: Session, user_id: str, kind: str) -> dict[str, dict[str, Any]]:
    return fold(_rows(db, user_id, kind))


def get(db: Session, user_id: str, kind: str, entity_id: str) -> dict[str, Any] | None:
    return latest_map(db, user_id, kind).get(str(entity_id))


def put(db: Session, user_id: str, kind: str, entity_id: str, payload: dict[str, Any]) -> dict[str, Any]:
    rows = _rows(db, user_id, kind)
    version = 0
    for row in rows:
        if row.entity_id == str(entity_id):
            version = max(version, int(row.version))
    clean = {k: v for k, v in payload.items() if not str(k).startswith("_")}
    row = SyncChangeModel(
        user_id=user_id,
        entity_type=kind,
        entity_id=str(entity_id),
        operation="upsert",
        version=version + 1,
        payload_json=json.dumps(clean, ensure_ascii=False, default=str),
        created_at=now_ms(),
    )
    db.add(row)
    db.flush()
    return _decode(row)


def delete(db: Session, user_id: str, kind: str, entity_id: str) -> bool:
    rows = _rows(db, user_id, kind)
    version = 0
    exists = False
    for row in rows:
        if row.entity_id == str(entity_id):
            version = max(version, int(row.version))
            exists = row.operation != "delete"
    if not exists:
        return False
    db.add(
        SyncChangeModel(
            user_id=user_id,
            entity_type=kind,
            entity_id=str(entity_id),
            operation="delete",
            version=version + 1,
            payload_json="{}",
            created_at=now_ms(),
        )
    )
    db.flush()
    return True


def delete_kind(db: Session, user_id: str, kind: str) -> int:
    removed = 0
    for entity_id, payload in latest_map(db, user_id, kind).items():
        if delete(db, user_id, kind, entity_id):
            removed += 1
    return removed