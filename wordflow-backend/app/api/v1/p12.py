"""P12 HTTP API: sentence-level media library, editorial releases, 4-stage practice."""
from __future__ import annotations

import json
from typing import Any, Literal

from fastapi import APIRouter, Depends, File, Form, Query, Response, UploadFile
from pydantic import BaseModel, ConfigDict, Field

from app.api.deps import get_current_user, require_roles
from app.core.exceptions import AppBusinessError
from app.models.all_models import UserModel
from app.services.p12 import store

router = APIRouter(prefix="/p12", tags=["P12 Context Media"])
staff = require_roles("content_editor", "reviewer", "admin")
editors = require_roles("content_editor", "admin")
reviewers = require_roles("reviewer", "admin")


def ok(data: Any) -> dict:
    return {"code": 0, "message": "ok", "data": data}


def fail(code: int, message: str, status: int = 422) -> AppBusinessError:
    return AppBusinessError(code, message, status)


class StageIn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    sentence: str = Field(min_length=1, max_length=500)
    translation: str = Field(min_length=1, max_length=500)
    answer: str = Field(min_length=1, max_length=160)
    accepted_answers: list[str] = Field(default_factory=list, max_length=12)
    prompt: str = Field(min_length=1, max_length=300)
    hint: str = Field(default="", max_length=300)
    mask: str = Field(default="", max_length=160)


class SceneCreate(BaseModel):
    model_config = ConfigDict(extra="forbid")
    scene_id: str | None = None
    title: str = Field(min_length=1, max_length=160)
    word: str = Field(min_length=1, max_length=120)
    sense_id: str = Field(min_length=1, max_length=80)
    meaning_zh: str = Field(min_length=1, max_length=200)
    stages: dict[str, StageIn]


class SceneEdit(BaseModel):
    model_config = ConfigDict(extra="forbid")
    revision: int
    title: str | None = None
    word: str | None = None
    sense_id: str | None = None
    meaning_zh: str | None = None
    stages: dict[str, StageIn] | None = None


class RevisionBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    revision: int | None = None


class ReasonBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    revision: int | None = None
    reason: str = Field(default="", max_length=500)


class BindingIn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    revision: int | None = None
    stage: Literal["understand", "recall", "transfer", "review"]
    role: Literal["image", "audio", "video"]
    asset_id: str = Field(min_length=1, max_length=64)
    asset_version: int = Field(ge=1)
    order: int | None = Field(default=None, ge=0, le=999)
    start_ms: int | None = Field(default=None, ge=0)
    end_ms: int | None = Field(default=None, ge=1)


class ReorderIn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    revision: int | None = None
    stage: Literal["understand", "recall", "transfer", "review"]
    role: Literal["image", "audio", "video"]
    ordered_ids: list[str] = Field(max_length=50)


class AssetMetaPatch(BaseModel):
    model_config = ConfigDict(extra="forbid")
    title: str | None = None
    alt_text: str | None = None
    language: str | None = None
    source: str | None = None
    author: str | None = None
    license: str | None = None
    license_basis: str | None = None
    attribution: str | None = None
    origin: str | None = None
    subtitles: list[dict] | None = None
    crop_preview: dict | None = None
    offline_ok: bool | None = None


class DecisionBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    decision: Literal["approve", "reject"]
    note: str = Field(default="", max_length=500)


class AnswerBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    stage: Literal["understand", "recall", "transfer", "review"]
    answer: str = Field(min_length=1, max_length=300)
    hint_used: bool = False


def _parse_subtitles(raw: str | None) -> list[dict] | None:
    if raw is None or not raw.strip():
        return None
    try:
        value = json.loads(raw)
    except Exception as exc:
        raise fail(42214, "字幕必须是合法 JSON 数组。", 422) from exc
    if not isinstance(value, list):
        raise fail(42214, "字幕必须是 JSON 数组。", 422)
    return value


def _parse_crop(raw: str | None) -> dict | None:
    if raw is None or not raw.strip():
        return None
    try:
        value = json.loads(raw)
    except Exception as exc:
        raise fail(42214, "裁切预览必须是合法 JSON 对象。", 422) from exc
    if not isinstance(value, dict):
        raise fail(42214, "裁切预览必须是 JSON 对象。", 422)
    return value


# ------------------------------------------------------------------ learner
@router.get("/learn/scenes")
def learn_scenes(user: UserModel = Depends(get_current_user)):
    return ok(store.learner_list())


@router.get("/learn/scenes/{scene_id}")
def learn_scene(scene_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.learner_locked_scene(scene_id))


@router.get("/learn/scenes/{scene_id}/hint")
def learn_hint(scene_id: str, stage: Literal["understand", "recall", "transfer", "review"],
               user: UserModel = Depends(get_current_user)):
    return ok(store.learner_hint(scene_id, stage))


@router.post("/learn/scenes/{scene_id}/answer")
def learn_answer(scene_id: str, body: AnswerBody, user: UserModel = Depends(get_current_user)):
    return ok(store.answer_scene(scene_id, body.stage, body.answer, body.hint_used, user))


@router.get("/learn/scenes/{scene_id}/offline-manifest")
def learn_offline_manifest(scene_id: str, user: UserModel = Depends(get_current_user)):
    return ok(store.learner_offline_manifest(scene_id))


@router.get("/learn/records")
def learn_records(scene_id: str | None = Query(None, max_length=64), limit: int = Query(50, ge=1, le=200),
                  user: UserModel = Depends(get_current_user)):
    return ok(store.learner_records(user, scene_id, limit))


@router.get("/assets/{asset_id}/versions/{version_no}/file")
def asset_file(asset_id: str, version_no: int, user: UserModel = Depends(get_current_user)):
    content, mime, sha, name = store.get_asset_file(asset_id, version_no, user)
    headers = {
        "Cache-Control": "private, no-store",
        "X-Content-Type-Options": "nosniff",
        "X-Asset-SHA256": sha,
        "Content-Disposition": f'inline; filename="{asset_id}-v{version_no}{"." + mime.split("/")[-1].replace("jpeg", "jpg").replace("mpeg", "mp3")}"',
    }
    return Response(content=content, media_type=mime, headers=headers)


# ------------------------------------------------------------------ admin assets
@router.get("/admin/assets")
def admin_assets(actor: UserModel = Depends(staff)):
    return ok(store.list_admin_assets())


@router.get("/admin/assets/{asset_id}")
def admin_asset(asset_id: str, actor: UserModel = Depends(staff)):
    return ok(store.get_admin_asset(asset_id))


async def _read_upload(file: UploadFile) -> bytes:
    data = await file.read(store.HARD_MAX + 1)
    if len(data) > store.HARD_MAX:
        raise fail(42210, "文件超过 50MB 上限。", 422)
    return data


@router.post("/admin/assets")
async def upload_asset(
    file: UploadFile = File(...),
    title: str = Form(...),
    origin: str = Form(...),
    asset_id: str | None = Form(None),
    declared_type: str = Form(""),
    alt_text: str = Form(""),
    language: str = Form("en"),
    source: str = Form(""),
    author: str = Form(""),
    license: str = Form(""),
    license_basis: str = Form(""),
    attribution: str = Form(""),
    subtitles: str | None = Form(None),
    crop_preview: str | None = Form(None),
    duration_ms: int | None = Form(None),
    offline_ok: bool = Form(True),
    actor: UserModel = Depends(editors),
):
    content = await _read_upload(file)
    meta = {
        "title": title, "origin": origin, "declared_type": declared_type or None, "alt_text": alt_text,
        "language": language, "source": source, "author": author, "license": license,
        "license_basis": license_basis, "attribution": attribution, "subtitles": _parse_subtitles(subtitles),
        "crop_preview": _parse_crop(crop_preview), "duration_ms": duration_ms, "offline_ok": offline_ok,
    }
    return ok(store.add_asset(content, file.filename or "upload", meta, str(actor.id), asset_id or None))


@router.post("/admin/assets/{asset_id}/replace")
async def replace_asset(
    asset_id: str,
    file: UploadFile = File(...),
    title: str | None = Form(None),
    declared_type: str = Form(""),
    alt_text: str | None = Form(None),
    language: str | None = Form(None),
    source: str | None = Form(None),
    author: str | None = Form(None),
    license: str | None = Form(None),
    license_basis: str | None = Form(None),
    attribution: str | None = Form(None),
    origin: str | None = Form(None),
    subtitles: str | None = Form(None),
    crop_preview: str | None = Form(None),
    duration_ms: int | None = Form(None),
    offline_ok: bool | None = Form(None),
    actor: UserModel = Depends(editors),
):
    content = await _read_upload(file)
    meta = {"title": title, "declared_type": declared_type or None, "alt_text": alt_text, "language": language,
            "source": source, "author": author, "license": license, "license_basis": license_basis,
            "attribution": attribution, "origin": origin, "subtitles": _parse_subtitles(subtitles),
            "crop_preview": _parse_crop(crop_preview), "duration_ms": duration_ms, "offline_ok": offline_ok}
    meta = {k: v for k, v in meta.items() if v is not None}
    return ok(store.replace_asset(asset_id, content, file.filename or "upload", meta, str(actor.id)))


@router.patch("/admin/assets/{asset_id}/versions/{version_no}")
def patch_asset_version(asset_id: str, version_no: int, body: AssetMetaPatch, actor: UserModel = Depends(editors)):
    return ok(store.update_version_meta(asset_id, version_no, body.model_dump(exclude_unset=True), str(actor.id)))


@router.post("/admin/assets/{asset_id}/versions/{version_no}/review")
def review_asset_version(asset_id: str, version_no: int, body: DecisionBody, actor: UserModel = Depends(reviewers)):
    return ok(store.review_version(asset_id, version_no, body.decision, body.note, str(actor.id)))


@router.post("/admin/assets/{asset_id}/revoke-license")
def revoke_asset_license(asset_id: str, body: ReasonBody, actor: UserModel = Depends(reviewers)):
    return ok(store.revoke_license(asset_id, body.reason, str(actor.id)))


@router.post("/admin/assets/{asset_id}/withdraw")
def withdraw_asset(asset_id: str, body: ReasonBody, actor: UserModel = Depends(reviewers)):
    return ok(store.withdraw_asset(asset_id, body.reason, str(actor.id)))


# ------------------------------------------------------------------ admin scenes
@router.get("/admin/scenes")
def admin_scenes(actor: UserModel = Depends(staff)):
    return ok(store.list_admin_scenes())


@router.post("/admin/scenes")
def create_scene(body: SceneCreate, actor: UserModel = Depends(editors)):
    return ok(store.create_scene(body.model_dump(), str(actor.id)))


@router.get("/admin/scenes/{scene_id}")
def admin_scene(scene_id: str, actor: UserModel = Depends(staff)):
    return ok(store.get_admin_scene(scene_id))


@router.patch("/admin/scenes/{scene_id}")
def edit_scene(scene_id: str, body: SceneEdit, actor: UserModel = Depends(editors)):
    return ok(store.update_scene(scene_id, body.model_dump(exclude_unset=True), str(actor.id)))


@router.post("/admin/scenes/{scene_id}/submit")
def submit_scene(scene_id: str, body: RevisionBody, actor: UserModel = Depends(editors)):
    return ok(store.submit_scene(scene_id, body.revision, str(actor.id)))


@router.post("/admin/scenes/{scene_id}/approve")
def approve_scene(scene_id: str, body: ReasonBody, actor: UserModel = Depends(reviewers)):
    return ok(store.decide_scene(scene_id, "approve", body.revision, body.reason, str(actor.id)))


@router.post("/admin/scenes/{scene_id}/reject")
def reject_scene(scene_id: str, body: ReasonBody, actor: UserModel = Depends(reviewers)):
    return ok(store.decide_scene(scene_id, "reject", body.revision, body.reason, str(actor.id)))


@router.post("/admin/scenes/{scene_id}/bindings")
def bind_scene(scene_id: str, body: BindingIn, actor: UserModel = Depends(editors)):
    return ok(store.bind_asset(scene_id, body.model_dump(), str(actor.id)))


@router.delete("/admin/scenes/{scene_id}/bindings/{binding_id}")
def unbind_scene(scene_id: str, binding_id: str, revision: int | None = Query(None),
                 actor: UserModel = Depends(editors)):
    return ok(store.remove_binding(scene_id, binding_id, revision, str(actor.id)))


@router.post("/admin/scenes/{scene_id}/bindings/reorder")
def reorder_scene_bindings(scene_id: str, body: ReorderIn, actor: UserModel = Depends(editors)):
    return ok(store.reorder_bindings(scene_id, body.stage, body.role, body.ordered_ids, body.revision, str(actor.id)))


@router.post("/admin/scenes/{scene_id}/publish")
def publish_scene(scene_id: str, body: ReasonBody, actor: UserModel = Depends(reviewers)):
    return ok(store.publish_scene(scene_id, body.revision, body.reason, str(actor.id)))


@router.post("/admin/scenes/{scene_id}/unpublish")
def unpublish_scene(scene_id: str, body: ReasonBody, actor: UserModel = Depends(reviewers)):
    return ok(store.unpublish_scene(scene_id, body.revision, body.reason, str(actor.id)))


@router.get("/admin/scenes/{scene_id}/versions")
def scene_versions(scene_id: str, actor: UserModel = Depends(staff)):
    return ok(store.list_versions(scene_id))


@router.get("/admin/scenes/{scene_id}/diff")
def scene_diff(scene_id: str, from_version: int = Query(..., alias="from", ge=1),
               to_version: int = Query(..., alias="to", ge=1), actor: UserModel = Depends(staff)):
    return ok(store.diff_versions(scene_id, from_version, to_version))


@router.post("/admin/scenes/{scene_id}/rollback/{version}")
def rollback_scene(scene_id: str, version: int, body: ReasonBody, actor: UserModel = Depends(reviewers)):
    return ok(store.rollback_scene(scene_id, version, body.reason, body.revision, str(actor.id)))


@router.get("/admin/library/export")
def export_library(actor: UserModel = Depends(staff)):
    lib, scenes = store.library_snapshot()
    return ok({"library": lib, "scenes": scenes})