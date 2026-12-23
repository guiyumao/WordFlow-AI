"""P13 HTTP API: exam import/attempt/recovery, reading, wrong-book, writing, speaking, AI review."""
from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Body, Depends, File, Form, Query, UploadFile
from pydantic import BaseModel, ConfigDict, Field

from app.api.deps import get_current_user, require_roles
from app.core.exceptions import AppBusinessError
from app.models.all_models import UserModel
from app.services.p13 import store

router = APIRouter(prefix="/p13", tags=["P13 Exam, Reading, Writing & Speaking"])
staff = require_roles("content_editor", "reviewer", "admin")


def ok(data: Any) -> dict:
    return {"code": 0, "message": "ok", "data": data}


def fail(code: int, message: str, status: int = 422) -> AppBusinessError:
    return AppBusinessError(code, message, status)


class VisibilityBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    visibility: str = "private"


class DecisionBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    decision: str = Field(pattern="^(approve|reject)$")


class ImportPreviewBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    content: dict[str, Any]


class ImportConfirmBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    title: str | None = None
    paper_id: str | None = None
    confirm_answers: bool = False
    allow_duplicate: bool = False
    content: dict[str, Any] | None = None


# ------------------------------------------------------------------ catalog & papers
@router.get("/catalog")
def catalog(user: UserModel = Depends(get_current_user)):
    return ok(store.catalog(user))


@router.get("/papers")
def papers(user: UserModel = Depends(get_current_user)):
    return ok(store.list_papers(user))


@router.get("/admin/papers")
def admin_papers(user: UserModel = Depends(staff)):
    return ok(store.admin_list_papers(user))


@router.get("/admin/summary")
def admin_summary(user: UserModel = Depends(staff)):
    return ok(store.admin_summary(user))


@router.post("/papers")
def create_paper(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    payload = dict(body.get("content") or body)
    visibility = str(body.get("visibility") or "private")
    return ok(store.create_paper(user, payload, visibility))


@router.get("/papers/{paper_id}")
def get_paper(paper_id: str, version: int | None = Query(None, ge=1),
              user: UserModel = Depends(get_current_user)):
    return ok(store.get_paper(paper_id, user, version))


@router.patch("/papers/{paper_id}")
def edit_paper(paper_id: str, body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.update_paper(paper_id, user, body))


@router.post("/papers/{paper_id}/submit")
def submit_paper(paper_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.submit_paper(paper_id, user))


@router.post("/papers/{paper_id}/review")
def review_paper(paper_id: str, body: DecisionBody, user: UserModel = Depends(get_current_user)):
    return ok(store.review_paper(paper_id, user, body.decision))


@router.post("/papers/{paper_id}/publish")
def publish_paper(paper_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.publish_paper(paper_id, user))


@router.post("/papers/{paper_id}/unpublish")
def unpublish_paper(paper_id: str, body: dict[str, Any] | None = Body(default=None), user: UserModel = Depends(get_current_user)):
    return ok(store.unpublish_paper(paper_id, user, body or {}))


@router.post("/papers/{paper_id}/rollback")
def rollback_paper(paper_id: str, body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.rollback_paper(paper_id, user, body))


@router.get("/papers/{paper_id}/versions")
def paper_versions(paper_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.paper_versions(paper_id, user))


@router.get("/papers/{paper_id}/diff")
def paper_diff(paper_id: str, frm: int = Query(..., alias="from", ge=1), to: int = Query(..., ge=1),
               user: UserModel = Depends(get_current_user)):
    return ok(store.paper_diff(paper_id, user, frm, to))


# ------------------------------------------------------------------ imports
@router.post("/imports/preview")
async def preview_import(
    file: UploadFile = File(...),
    system_id: str = Form("GENERAL"),
    year: str = Form(""),
    title: str = Form(""),
    duration_min: str = Form("60"),
    user: UserModel = Depends(get_current_user),
):
    raw = await file.read(store.settings.p13_import_max_bytes + 1)
    base = {"system_id": system_id, "year": year, "title": title, "duration_min": duration_min or 60}
    return ok(store.preview_import(user, file.filename or "import", raw, base))


@router.put("/imports/{preview_id}")
def update_import(preview_id: str, body: ImportPreviewBody, user: UserModel = Depends(get_current_user)):
    return ok(store.update_import_preview(user, preview_id, body.content))


@router.post("/imports/{preview_id}/confirm")
def confirm_import(preview_id: str, body: ImportConfirmBody, user: UserModel = Depends(get_current_user)):
    return ok(store.confirm_import(user, preview_id, body.model_dump()))


# ------------------------------------------------------------------ attempts & sync
@router.post("/attempts")
def create_attempt(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.create_attempt(user, body))


@router.get("/attempts")
def list_attempts(status: str = Query("", max_length=32), user: UserModel = Depends(get_current_user)):
    return ok(store.list_attempts(user, status))


@router.get("/attempts/{attempt_id}")
def get_attempt(attempt_id: str, device_id: str = Query("", max_length=120), user: UserModel = Depends(get_current_user)):
    return ok(store.get_attempt(attempt_id, user, device_id))


@router.post("/attempts/{attempt_id}/takeover")
def takeover_attempt(attempt_id: str, body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.takeover_attempt(attempt_id, user, str(body.get("device_id") or "")))


@router.patch("/attempts/{attempt_id}")
def save_attempt(attempt_id: str, body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.save_attempt(attempt_id, user, body))


@router.post("/attempts/{attempt_id}/submit")
def submit_attempt(attempt_id: str, body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.submit_attempt(attempt_id, user, body))


@router.post("/sync/attempts")
def sync_attempts(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.sync_attempts(user, body))


# ------------------------------------------------------------------ wrongbook
@router.get("/wrongbook")
def wrongbook(include_archived: bool = Query(True), user: UserModel = Depends(get_current_user)):
    return ok(store.list_wrongbook(user, include_archived))


@router.patch("/wrongbook/{item_key}")
def patch_wrongbook(item_key: str, body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.patch_wrongbook(user, item_key, body))


# ------------------------------------------------------------------ reading & vocab
@router.get("/vocab/lookup")
def vocab_lookup(word: str = Query(..., min_length=1, max_length=64), user: UserModel = Depends(get_current_user)):
    return ok(store.vocab_lookup(user, word))


@router.get("/vocab/favorites")
def favorites(user: UserModel = Depends(get_current_user)):
    return ok(store.list_favorites(user))


@router.post("/vocab/favorite")
def add_favorite(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.add_favorite(user, body))


@router.delete("/vocab/favorite/{word}")
def remove_favorite(word: str, user: UserModel = Depends(get_current_user)):
    return ok(store.remove_favorite(user, word))


@router.post("/vocab/favorite/{word}/review")
def favorite_review(word: str, user: UserModel = Depends(get_current_user)):
    return ok(store.add_favorite_to_review(user, word))


@router.get("/reading/{paper_id}")
def reading_material(paper_id: str, version: int | None = Query(None, ge=1),
                     user: UserModel = Depends(get_current_user)):
    return ok(store.reading_material(user, paper_id, version))


@router.get("/reading/{paper_id}/annotations")
def reading_annotations(paper_id: str, version: int | None = Query(None, ge=1),
                        user: UserModel = Depends(get_current_user)):
    return ok(store.get_annotations(user, paper_id, version))


@router.post("/reading/{paper_id}/annotations")
def save_reading_annotations(paper_id: str, body: dict[str, Any] = Body(...),
                             user: UserModel = Depends(get_current_user)):
    return ok(store.save_annotations(user, paper_id, body))


# ------------------------------------------------------------------ writing
@router.get("/writing/prompts")
def writing_prompts(user: UserModel = Depends(get_current_user)):
    return ok(store.writing_prompts())


@router.get("/writing/drafts/{prompt_id}")
def writing_draft(prompt_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.get_writing_draft(user, prompt_id))


@router.put("/writing/drafts/{prompt_id}")
def save_writing_draft(prompt_id: str, body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.save_writing_draft(user, prompt_id, body))


@router.post("/writing/submissions")
def submit_writing(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.submit_writing(user, body))


@router.get("/writing/submissions")
def writing_submissions(user: UserModel = Depends(get_current_user)):
    return ok(store.list_writing_submissions(user))


@router.get("/writing/submissions/{submission_id}")
def writing_submission(submission_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.writing_submission(user, submission_id))


@router.post("/writing/submissions/{submission_id}/feedback")
def regenerate_writing_feedback(submission_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.regenerate_writing_feedback(user, submission_id))


@router.patch("/writing/submissions/{submission_id}/feedbacks/{feedback_id}/suggestions/{suggestion_id}")
def suggestion_state(submission_id: str, feedback_id: str, suggestion_id: str, body: dict[str, Any] = Body(...),
                     user: UserModel = Depends(get_current_user)):
    return ok(store.set_suggestion_state(user, submission_id, feedback_id, suggestion_id, str(body.get("action") or "")))


@router.get("/writing/compare")
def compare_writing(from_id: str = Query(..., alias="from"), to_id: str = Query(..., alias="to"),
                    user: UserModel = Depends(get_current_user)):
    return ok(store.compare_writing(user, from_id, to_id))


# ------------------------------------------------------------------ speaking
@router.get("/speaking/scenarios")
def speaking_scenarios(user: UserModel = Depends(get_current_user)):
    return ok(store.speaking_scenarios())


@router.post("/speaking/sessions")
def create_speaking_session(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.create_speaking_session(user, body))


@router.get("/speaking/sessions")
def list_speaking_sessions(user: UserModel = Depends(get_current_user)):
    return ok(store.list_speaking_sessions(user))


@router.get("/speaking/sessions/{session_id}")
def get_speaking_session(session_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.get_speaking_session(user, session_id))


@router.post("/speaking/sessions/{session_id}/turns")
def append_speaking_turn(session_id: str, body: dict[str, Any] = Body(...),
                         user: UserModel = Depends(get_current_user)):
    return ok(store.append_speaking_turn(user, session_id, body))


@router.post("/speaking/recordings")
def register_recording(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.register_recording(user, body))


@router.get("/speaking/recordings/{recording_id}")
def get_recording(recording_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.get_recording(user, recording_id))


@router.delete("/speaking/recordings/{recording_id}")
def delete_recording(recording_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.delete_recording(user, recording_id))


# ------------------------------------------------------------------ AI review
@router.post("/ai/generate-question")
def generate_ai_question(body: dict[str, Any] = Body(...), user: UserModel = Depends(get_current_user)):
    return ok(store.generate_ai_candidate(user, body))


@router.get("/ai/candidates")
def ai_candidates(user: UserModel = Depends(staff)):
    return ok(store.list_ai_candidates(user))