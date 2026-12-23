"""Scene editorial state machine. Only immutable released snapshots reach learners."""
from datetime import datetime, timezone
from typing import Literal

from fastapi import APIRouter, Depends, Query
from sqlalchemy import and_, func, select, update
from sqlalchemy.exc import IntegrityError, OperationalError
from sqlalchemy.orm import Session

from app.api.deps import get_current_user, require_roles
from app.core.exceptions import AppBusinessError
from app.database.session import get_db
from app.models.all_models import UserModel
from app.models.scene_workflow import EditorialAudit as Audit, EditorialRelease as Release, EditorialScene as Scene
from app.schemas.scene_workflow import Create, Edit, Status, Transition

router = APIRouter(tags=["scene-editorial"])
staff = require_roles("content_editor", "reviewer", "admin")
editors = require_roles("content_editor", "admin")


def reply(data):
    return {"code": 0, "message": "ok", "data": data}


def fail(status, msg):
    raise AppBusinessError(status * 100 + 11, msg, status)


def searchkey(content):
    return " ".join(content[k].casefold() for k in ("target", "phrase", "meaning", "scene"))


def search(stmt, col, q):
    term = q.strip().casefold()
    return stmt.where(col.contains(term, autoescape=True)) if term else stmt


def page(db, stmt, order, limit, offset, mapper):
    total = db.scalar(select(func.count()).select_from(stmt.subquery()))
    return reply({"items": [mapper(r) for r in db.scalars(stmt.order_by(*order).limit(limit).offset(offset))],
                  "total": total})


def utcnow():
    return datetime.now(timezone.utc)


def epoch_ms(value):
    """Release timestamps as epoch milliseconds; SQLite hands back naive datetimes."""
    if value is None:
        return 0
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return int(value.timestamp() * 1000)


def live():
    """Conditions for the release a learner may see.

    A scene with a published release stays readable while a newer draft is in review, but an
    explicit offline (unpublish) hides it from both list and detail until it is re-listed.
    """
    return and_(Scene.id == Release.scene_id, Scene.published_version == Release.version,
                Scene.status != "offline")


def released(row):
    return {"id": row.scene_id, "version": row.version, "content": row.content,
            "published_at": epoch_ms(row.published_at)}


def row_data(row):
    return dict(id=row.id, revision=row.revision, status=row.status, author_id=row.author_id,
                submitter_id=row.submitter_id, published_version=row.published_version,
                content=row.content, reason=row.reason, updated_at=row.updated_at)


def get_row(db, scene_id):
    row = db.get(Scene, scene_id)
    if row is None:
        fail(404, "未找到该场景")
    return row


def before(row):
    return (row.status, row.published_version)


def audit(db, row, actor, action, prior, reason=""):
    db.add(Audit(scene_id=row.id, actor_id=actor.id, action=action, from_status=prior[0],
                 to_status=row.status, from_version=prior[1], to_version=row.published_version,
                 revision=row.revision, reason=reason, created_at=utcnow()))


def commit(db):
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        fail(409, "搭配或版本已存在，请刷新后核对")
    except OperationalError as exc:
        db.rollback()
        if "locked" in str(exc.orig).lower():
            fail(409, "正在处理另一项编辑，请刷新再试")
        raise


def reserve(db, row, revision):
    # Atomically claim this revision, even on SQLite where SELECT FOR UPDATE is ignored.
    if row.revision != revision:
        fail(409, "此页面的版本已过期，请刷新后再操作")
    try:
        result = db.execute(update(Scene).where(Scene.id == row.id, Scene.revision == revision)
                            .values(revision=revision + 1, updated_at=utcnow())
                            .execution_options(synchronize_session=False))
    except OperationalError as exc:
        db.rollback()
        if "locked" in str(exc.orig).lower():
            fail(409, "另一项操作先更新了场景，请刷新重试")
        raise
    if result.rowcount != 1:
        db.rollback()
        fail(409, "此页面的版本已过期，请刷新后再操作")
    db.refresh(row)


@router.get("/scenes")
def published_list(q: str = Query("", max_length=160), limit: int = Query(50, ge=1, le=200),
                   offset: int = Query(0, ge=0), user: UserModel = Depends(get_current_user),
                   db: Session = Depends(get_db)):
    # Query release search_text only: unpublished working copies must not affect hits.
    stmt = select(Release).join(Scene, live())
    return page(db, search(stmt, Release.search_text, q), [Release.scene_id], limit, offset, released)


@router.get("/scenes/{scene_id}")
def published_detail(scene_id: int, user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    release = db.scalar(select(Release).join(Scene, live()).where(Scene.id == scene_id))
    if release is None:
        fail(404, "未找到已发布的场景")
    return reply(released(release))


@router.get("/admin/scenes")
def editorial_list(q: str = Query("", max_length=160), status: Status | None = None,
                   limit: int = Query(50, ge=1, le=200), offset: int = Query(0, ge=0),
                   actor: UserModel = Depends(staff), db: Session = Depends(get_db)):
    stmt = search(select(Scene), Scene.search_text, q)
    if status is not None:
        stmt = stmt.where(Scene.status == status)
    return page(db, stmt, [Scene.updated_at.desc(), Scene.id.desc()], limit, offset, row_data)


@router.get("/admin/scenes/{scene_id}")
def editorial_detail(scene_id: int, actor: UserModel = Depends(staff), db: Session = Depends(get_db)):
    return reply(row_data(get_row(db, scene_id)))


@router.post("/admin/scenes")
def create(body: Create, actor: UserModel = Depends(editors), db: Session = Depends(get_db)):
    c = body.content.model_dump()
    row = Scene(phrase_key=c["phrase"], content=c, search_text=searchkey(c), status="draft", revision=1,
                author_id=actor.id, published_version=0, reason="", updated_at=utcnow())
    db.add(row)
    try:
        db.flush()
    except IntegrityError:
        db.rollback()
        fail(409, "已存在相同搭配的场景")
    audit(db, row, actor, "create", (None, 0))
    commit(db)
    return reply(row_data(row))


@router.patch("/admin/scenes/{scene_id}")
def edit(scene_id: int, body: Edit, actor: UserModel = Depends(editors), db: Session = Depends(get_db)):
    row = get_row(db, scene_id)
    if row.status == "offline":
        fail(409, "已下架场景请先重新上架，再修改")
    if row.status not in ("draft", "rejected", "published"):
        fail(409, "先退回审核中的场景，才能修改")
    if row.status != "published" and actor.id != row.author_id and actor.role != "admin":
        fail(403, "只能修改自己的草稿")
    c = body.content.model_dump()
    if row.published_version and row.phrase_key != c["phrase"]:
        fail(422, "已发布搭配的标识不可改；不同搭配请建新场景")
    prior = before(row)
    reserve(db, row, body.revision)
    row.content, row.phrase_key, row.search_text = c, c["phrase"], searchkey(c)
    row.status, row.author_id, row.submitter_id, row.reason = "draft", actor.id, None, ""
    audit(db, row, actor, "edit", prior)
    commit(db)
    return reply(row_data(row))


@router.get("/admin/scenes/{scene_id}/versions")
def versions(scene_id: int, limit: int = Query(50, ge=1, le=200), offset: int = Query(0, ge=0),
             actor: UserModel = Depends(staff), db: Session = Depends(get_db)):
    get_row(db, scene_id)
    return page(db, select(Release).where(Release.scene_id == scene_id), [Release.version.desc()],
                limit, offset, lambda r: dict(version=r.version, content=r.content, restored_from=r.restored_from,
                                               publisher_id=r.publisher_id, published_at=r.published_at))


@router.get("/admin/scenes/{scene_id}/audit")
def audit_list(scene_id: int, limit: int = Query(50, ge=1, le=200), offset: int = Query(0, ge=0),
               actor: UserModel = Depends(staff), db: Session = Depends(get_db)):
    get_row(db, scene_id)
    return page(db, select(Audit).where(Audit.scene_id == scene_id), [Audit.id.desc()], limit, offset,
                lambda r: {k: getattr(r, k) for k in ("id", "action", "actor_id", "from_status", "to_status",
                         "from_version", "to_version", "revision", "reason", "created_at")})


@router.post("/admin/scenes/{scene_id}/{action}")
def transition(scene_id: int,
               action: Literal["submit", "reject", "approve", "publish", "rollback", "unpublish", "relist"],
               body: Transition, actor: UserModel = Depends(staff), db: Session = Depends(get_db)):
    row = get_row(db, scene_id)
    if action == "submit":
        if actor.role not in ("content_editor", "admin") or (actor.id != row.author_id and actor.role != "admin"):
            fail(403, "只能提交自己可编辑的草稿")
    elif actor.role not in ("reviewer", "admin"):
        fail(403, "需要审核发布权限")
    if action in ("approve", "reject") and actor.id in (row.submitter_id, row.author_id):
        fail(403, "不能审核自己编写或提交的场景")
    if action in ("reject", "rollback", "unpublish") and not body.reason:
        fail(422, "请填写操作原因")
    if (action == "rollback") != (body.version is not None):
        fail(422, "只有回滚操作需要指定历史版本")
    expected = {"submit": "draft", "approve": "submitted", "reject": "submitted",
                "publish": "approved", "rollback": "published", "unpublish": "published",
                "relist": "offline"}
    if row.status != expected[action]:
        fail(409, "当前状态不允许此操作，请刷新")
    prior = before(row)
    restore = None
    if action == "rollback":
        restore = db.get(Release, (row.id, body.version))
        if restore is None or restore.version >= row.published_version:
            fail(422, "必须选择本场景已发布过的较早版本")
    reserve(db, row, body.revision)
    row.reason = body.reason
    if action == "submit":
        row.status, row.submitter_id = "submitted", actor.id
    elif action == "approve":
        row.status = "approved"
    elif action == "reject":
        row.status = "rejected"
    elif action == "unpublish":
        # Hide the live release from learners without deleting history; the audit row keeps why.
        row.status = "offline"
    elif action == "relist":
        row.status = "published"
    else:
        if restore is not None:
            row.content = dict(restore.content)
            row.search_text = searchkey(row.content)
        row.published_version += 1
        row.status = "published"
        db.add(Release(scene_id=row.id, version=row.published_version, content=dict(row.content),
                       search_text=row.search_text, publisher_id=actor.id, published_at=utcnow(),
                       restored_from=restore.version if restore is not None else None))
    audit(db, row, actor, action, prior, body.reason)
    commit(db)
    return reply(row_data(row))
