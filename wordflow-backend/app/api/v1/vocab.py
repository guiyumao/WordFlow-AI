"""P16 vocabulary backbone + cloud sentences/notes for the Web learner portal."""
from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Body, Depends, Query
from sqlalchemy.orm import Session

from app.api.deps import get_current_user
from app.database.session import get_db
from app.models.all_models import UserModel
from app.services.vocab import store

router = APIRouter(tags=["Vocabulary & Personal Content (Web)"])


def ok(data: Any) -> dict:
    return {"code": 0, "message": "ok", "data": data}


@router.get("/vocab/packs")
def vocab_packs(user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    return ok(store.packs_overview(db, user.id))


@router.get("/vocab/packs/{pack_id}/words")
def vocab_pack_words(pack_id: str, limit: int = Query(50, ge=1, le=200), offset: int = Query(0, ge=0),
                     user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    return ok(store.pack_words(db, user.id, pack_id, limit=limit, offset=offset))


@router.get("/vocab/queue")
def vocab_queue(pack_id: str = Query("CET4"), mode: str = Query("mixed"),
                limit: int = Query(10, ge=1, le=50),
                user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    return ok(store.study_queue(db, user.id, pack_id, mode=mode, limit=limit))


@router.post("/vocab/review")
def vocab_review(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user),
                 db: Session = Depends(get_db)):
    return ok(store.submit_review(db, user, body))


@router.get("/sentences")
def sentences(include_deleted: bool = Query(False), user: UserModel = Depends(get_current_user),
              db: Session = Depends(get_db)):
    return ok(store.list_sentences(db, user.id, include_deleted=include_deleted))


@router.put("/sentences")
def upsert_sentence(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user),
                    db: Session = Depends(get_db)):
    return ok(store.put_sentence(db, user, body))


@router.delete("/sentences/{sentence_id}")
def remove_sentence(sentence_id: str, user: UserModel = Depends(get_current_user),
                    db: Session = Depends(get_db)):
    return ok(store.delete_sentence(db, user, sentence_id))


@router.get("/notes")
def notes(include_deleted: bool = Query(False), user: UserModel = Depends(get_current_user),
          db: Session = Depends(get_db)):
    return ok(store.list_notes(db, user.id, include_deleted=include_deleted))


@router.put("/notes")
def upsert_note(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user),
                db: Session = Depends(get_db)):
    return ok(store.put_note(db, user, body))


@router.delete("/notes/{note_id}")
def remove_note(note_id: str, user: UserModel = Depends(get_current_user),
                db: Session = Depends(get_db)):
    return ok(store.delete_note(db, user, note_id))