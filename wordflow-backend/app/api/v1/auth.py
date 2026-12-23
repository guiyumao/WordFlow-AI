import time

from fastapi import APIRouter, Depends
from sqlalchemy import delete, func, select, text
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.api.deps import get_current_device, get_current_user, require_admin
from app.services.account_roles import assign_role
from app.core.config import settings
from app.core.exceptions import AppBusinessError
from app.core.security import (
    hash_password,
    hash_token,
    issue_access_token,
    issue_refresh_token,
    jwt_decode,
    new_id,
    new_refresh_token,
    password_issue,
    verify_password,
    InvalidToken,
)
from app.database.session import data_backend_name, get_db
from app.models.all_models import (
    AIConversationModel,
    AIStoryModel,
    AuthSessionModel,
    CheckinRecordModel,
    ExamAttemptModel,
    LoginLogModel,
    ReviewLogModel,
    SyncChangeModel,
    TokenUsageLogModel,
    UserDeviceModel,
    UserModel,
    UserProfileModel,
    UserSettingsModel,
    UserWordProgressModel,
    WrongQuestionModel,
)
from app.models.scene_practice import ScenePracticeModel
from app.schemas.auth_schemas import (
    ChangePasswordRequest,
    ClaimLegacyRequest,
    LoginRequest,
    LogoutRequest,
    ProfileUpdateRequest,
    RefreshRequest,
    RegisterRequest,
    RoleUpdateRequest,
)

router = APIRouter(prefix="/auth", tags=["Authentication"])

_FAILURES: dict[str, list[float]] = {}


def now_ms() -> int:
    return int(time.time() * 1000)


def public_user(user: UserModel, profile: UserProfileModel | None) -> dict:
    return {
        "id": user.id,
        "username": user.username,
        "email": user.email,
        "role": user.role,
        "is_admin": user.role == "admin",
        "nickname": (profile.nickname if profile else "") or user.username,
        "avatar": profile.avatar if profile else "",
        "english_level": profile.english_level if profile else "B2",
        "current_goal": profile.current_goal if profile else "",
        "target_exam": profile.target_exam if profile else "CET4",
    }


def _touch_device(db: Session, user_id: str, device) -> UserDeviceModel:
    row = (
        db.query(UserDeviceModel)
        .filter(UserDeviceModel.user_id == user_id, UserDeviceModel.device_id == device.device_id)
        .one_or_none()
    )
    stamp = now_ms()
    if row is None:
        row = UserDeviceModel(
            id=new_id(), user_id=user_id, device_id=device.device_id,
            device_name=device.device_name, platform=device.platform,
            app_version=device.app_version, first_seen_at=stamp, last_seen_at=stamp,
            status="active",
        )
        db.add(row)
    else:
        row.device_name = device.device_name or row.device_name
        row.platform = device.platform or row.platform
        row.app_version = device.app_version or row.app_version
        row.last_seen_at = stamp
        row.status = "active"
    return row


def _issue_tokens(db: Session, user: UserModel, device, session_id: str) -> dict:
    access = issue_access_token(user.id, device.device_id, session_id)
    refresh = issue_refresh_token(user.id, device.device_id, session_id)
    session = db.get(AuthSessionModel, session_id)
    if session is not None:
        session.refresh_token_hash = hash_token(refresh)
        session.last_used_at = now_ms()
    return {
        "server_instance_id": settings.server_instance_id.strip(),
        "access_token": access,
        "refresh_token": refresh,
        "token_type": "bearer",
        "expires_in": settings.access_token_ttl_min * 60,
        "refresh_expires_in": settings.refresh_token_ttl_days * 86400,
    }


def _assert_not_rate_limited(username: str) -> None:
    stamps = _FAILURES.get(username, [])
    cutoff = time.time() - settings.login_failure_window_sec
    stamps = [stamp for stamp in stamps if stamp >= cutoff]
    _FAILURES[username] = stamps
    if len(stamps) >= settings.login_max_failures:
        raise AppBusinessError(42901, "登录失败次数过多，请稍后再试。", 429)


def _record_failure(username: str) -> None:
    _FAILURES.setdefault(username, []).append(time.time())


@router.post("/register")
def register(req: RegisterRequest, db: Session = Depends(get_db)):
    problem = password_issue(req.password)
    if problem:
        raise AppBusinessError(42201, problem, 422)
    if db.query(UserModel).filter(func.lower(UserModel.username) == req.username.lower()).first():
        raise AppBusinessError(40901, "用户名已被占用。", 409)
    if req.email and db.query(UserModel).filter(UserModel.email == req.email.lower()).first():
        raise AppBusinessError(40902, "邮箱已被占用。", 409)

    user = UserModel(
        id=new_id(), username=req.username, email=(req.email.lower() if req.email else None),
        password_hash=hash_password(req.password), status="active", role="student", is_admin=False,
    )
    profile = UserProfileModel(user_id=user.id, nickname=req.nickname or req.username)
    settings_row = UserSettingsModel(user_id=user.id, updated_at=now_ms())
    db.add_all([user, profile, settings_row])
    try:
        db.flush()  # ensure users row exists before auth_sessions/login_logs reference it
    except IntegrityError as exc:
        # Two devices may register the same username at the same instant; PostgreSQL decides
        # the winner through uq_users_username, and the loser must get a clean 409, not a 500.
        db.rollback()
        raise AppBusinessError(40901, "用户名已被占用。", 409) from exc

    device = _touch_device(db, user.id, req.device)
    session = AuthSessionModel(
        id=new_id(), user_id=user.id, device_id=req.device.device_id,
        refresh_token_hash="", expires_at=now_ms() + settings.refresh_token_ttl_days * 86400000,
        revoked_at=0, last_used_at=now_ms(), created_at=now_ms(),
    )
    db.add(session)
    db.add(LoginLogModel(user_id=user.id, device_id=req.device.device_id, action="register", created_at=now_ms()))
    try:
        db.commit()
    except IntegrityError as exc:
        db.rollback()
        raise AppBusinessError(40903, "用户名或邮箱已被占用。", 409) from exc

    tokens = _issue_tokens(db, user, req.device, session.id)
    db.commit()
    return {
        "code": 0, "message": "ok",
        "data": {**tokens, "user": public_user(user, profile), "device_id": device.device_id},
    }


@router.post("/login")
def login(req: LoginRequest, db: Session = Depends(get_db)):
    _assert_not_rate_limited(req.username.lower())
    user = db.query(UserModel).filter(func.lower(UserModel.username) == req.username.lower()).first()
    if user is None or user.status != "active" or user.deleted_at is not None \
            or not verify_password(req.password, user.password_hash):
        _record_failure(req.username.lower())
        db.add(LoginLogModel(device_id=req.device.device_id, action="login_failed", detail="invalid_credentials",
                             created_at=now_ms()))
        db.commit()
        raise AppBusinessError(40104, "用户名或密码不正确。", 401)

    _FAILURES.pop(req.username.lower(), None)
    profile = db.get(UserProfileModel, user.id)
    device = _touch_device(db, user.id, req.device)
    session = AuthSessionModel(
        id=new_id(), user_id=user.id, device_id=req.device.device_id,
        refresh_token_hash="", expires_at=now_ms() + settings.refresh_token_ttl_days * 86400000,
        revoked_at=0, last_used_at=now_ms(), created_at=now_ms(),
    )
    db.add(session)
    db.add(LoginLogModel(user_id=user.id, device_id=req.device.device_id, action="login", created_at=now_ms()))
    db.commit()

    tokens = _issue_tokens(db, user, req.device, session.id)
    db.commit()
    return {"code": 0, "message": "ok",
            "data": {**tokens, "user": public_user(user, profile), "device_id": device.device_id}}


@router.post("/refresh")
def refresh(req: RefreshRequest, db: Session = Depends(get_db)):
    try:
        claims = jwt_decode(req.refresh_token, expected_kind="refresh")
    except InvalidToken as exc:
        raise AppBusinessError(40105, "登录状态已失效，请重新登录。", 401) from exc
    session = db.get(AuthSessionModel, claims.get("sid"))
    if (session is None or session.revoked_at or session.expires_at <= now_ms()
            or session.user_id != claims.get("sub") or session.device_id != claims.get("dev")):
        raise AppBusinessError(40105, "登录状态已失效，请重新登录。", 401)
    if session.refresh_token_hash != hash_token(req.refresh_token):
        # Reuse of a rotated refresh token: revoke the whole session family.
        session.revoked_at = now_ms()
        db.commit()
        raise AppBusinessError(40106, "检测到异常登录状态，请重新登录。", 401)
    user = db.get(UserModel, claims.get("sub"))
    if user is None or user.status != "active" or user.deleted_at is not None:
        raise AppBusinessError(40103, "账号不可用，请重新登录。", 401)

    # Legacy clients may send a regenerated device ID on refresh. Keep the
    # existing session bound to its original device; never reassign credentials.
    device = req.device if req.device and req.device.device_id == session.device_id else None
    if device is not None:
        _touch_device(db, user.id, device)
    else:
        class _Device:
            device_id = session.device_id
            device_name = ""
            platform = "android"
            app_version = ""
        device = _Device()
    session.refresh_token_hash = ""
    tokens = _issue_tokens(db, user, device, session.id)
    db.add(LoginLogModel(user_id=user.id, device_id=session.device_id, action="refresh", created_at=now_ms()))
    db.commit()
    return {"code": 0, "message": "ok",
            "data": {**tokens, "user": public_user(user, db.get(UserProfileModel, user.id))}}


@router.post("/logout")
def logout(req: LogoutRequest, user: UserModel = Depends(get_current_user),
           device_id: str = Depends(get_current_device), db: Session = Depends(get_db)):
    if req.all_devices:
        db.query(AuthSessionModel).filter(
            AuthSessionModel.user_id == user.id, AuthSessionModel.revoked_at == 0
        ).update({AuthSessionModel.revoked_at: now_ms()})
    elif req.refresh_token:
        try:
            claims = jwt_decode(req.refresh_token, expected_kind="refresh")
        except InvalidToken:
            claims = {}
        session = db.get(AuthSessionModel, claims.get("sid", ""))
        if session is not None and session.user_id == user.id:
            session.revoked_at = now_ms()
            db.query(UserDeviceModel).filter(
                UserDeviceModel.user_id == user.id, UserDeviceModel.device_id == session.device_id
            ).update({UserDeviceModel.status: "logged_out"})
    else:
        db.query(AuthSessionModel).filter(
            AuthSessionModel.user_id == user.id,
            AuthSessionModel.device_id == device_id,
            AuthSessionModel.revoked_at == 0,
        ).update({AuthSessionModel.revoked_at: now_ms()})
    db.add(LoginLogModel(user_id=user.id, device_id="", action="logout", created_at=now_ms()))
    db.commit()
    return {"code": 0, "message": "ok", "data": {"logged_out": True}}


@router.get("/me")
def me(user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    return {"code": 0, "message": "ok",
            "data": {"user": public_user(user, db.get(UserProfileModel, user.id)),
                     "settings": _settings_payload(db.get(UserSettingsModel, user.id))}}


def _settings_payload(row: UserSettingsModel | None) -> dict:
    if row is None:
        return {}
    return {
        "daily_new_word_goal": row.daily_new_word_goal,
        "daily_review_goal": row.daily_review_goal,
        "daily_study_minutes": row.daily_study_minutes,
        "reminder_enabled": row.reminder_enabled,
        "reminder_time": row.reminder_time,
        "time_zone": row.time_zone,
        "preferred_language": row.preferred_language,
        "preferred_theme": row.preferred_theme,
        "version": row.version,
        "updated_at": row.updated_at,
    }


@router.patch("/profile")
def update_profile(req: ProfileUpdateRequest, user: UserModel = Depends(get_current_user),
                   db: Session = Depends(get_db)):
    profile = db.get(UserProfileModel, user.id)
    if profile is None:
        profile = UserProfileModel(user_id=user.id)
        db.add(profile)
    for field in ("nickname", "english_level", "current_goal", "target_exam", "avatar"):
        value = getattr(req, field)
        if value is not None:
            setattr(profile, field, value)
    db.commit()
    return {"code": 0, "message": "ok", "data": {"user": public_user(user, profile)}}


@router.post("/change-password")
def change_password(req: ChangePasswordRequest, user: UserModel = Depends(get_current_user),
                    db: Session = Depends(get_db)):
    if not verify_password(req.current_password, user.password_hash):
        raise AppBusinessError(40107, "当前密码不正确。", 401)
    problem = password_issue(req.new_password)
    if problem:
        raise AppBusinessError(42202, problem, 422)
    user.password_hash = hash_password(req.new_password)
    db.query(AuthSessionModel).filter(
        AuthSessionModel.user_id == user.id, AuthSessionModel.revoked_at == 0
    ).update({AuthSessionModel.revoked_at: now_ms()})
    db.add(LoginLogModel(user_id=user.id, device_id="", action="password_changed", created_at=now_ms()))
    db.commit()
    return {"code": 0, "message": "ok", "data": {"changed": True, "re_login_required": True}}


@router.get("/devices")
def list_devices(user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    devices = db.query(UserDeviceModel).filter(UserDeviceModel.user_id == user.id).all()
    sessions = db.query(AuthSessionModel).filter(
        AuthSessionModel.user_id == user.id, AuthSessionModel.revoked_at == 0,
        AuthSessionModel.expires_at > now_ms(),
    ).all()
    active = {session.device_id for session in sessions}
    return {
        "code": 0, "message": "ok",
        "data": [
            {
                "device_id": device.device_id,
                "device_name": device.device_name,
                "platform": device.platform,
                "app_version": device.app_version,
                "last_seen_at": device.last_seen_at,
                "status": "active" if device.device_id in active else "logged_out",
            }
            for device in devices
        ],
    }


@router.delete("/devices/{device_id}")
def revoke_device(device_id: str, user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    db.query(AuthSessionModel).filter(
        AuthSessionModel.user_id == user.id, AuthSessionModel.device_id == device_id,
        AuthSessionModel.revoked_at == 0,
    ).update({AuthSessionModel.revoked_at: now_ms()})
    db.query(UserDeviceModel).filter(
        UserDeviceModel.user_id == user.id, UserDeviceModel.device_id == device_id
    ).update({UserDeviceModel.status: "revoked"})
    db.add(LoginLogModel(user_id=user.id, device_id=device_id, action="device_revoked", created_at=now_ms()))
    db.commit()
    return {"code": 0, "message": "ok", "data": {"revoked": True}}


def _legacy_counts(db: Session) -> dict:
    return {
        "word_progress": db.query(UserWordProgressModel).filter(
            UserWordProgressModel.user_id == settings.legacy_scope).count(),
        "review_logs": db.query(ReviewLogModel).filter(
            ReviewLogModel.user_id == settings.legacy_scope).count(),
        "exam_attempts": db.query(ExamAttemptModel).filter(
            ExamAttemptModel.user_id == settings.legacy_scope).count(),
        "wrong_questions": db.query(WrongQuestionModel).filter(
            WrongQuestionModel.user_id == settings.legacy_scope).count(),
        "ai_stories": db.query(AIStoryModel).filter(AIStoryModel.user_id == settings.legacy_scope).count(),
        "ai_conversations": db.query(AIConversationModel).filter(
            AIConversationModel.user_id == settings.legacy_scope).count(),
    }


@router.get("/legacy-data")
def legacy_data_summary(user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    return {"code": 0, "message": "ok", "data": _legacy_counts(db)}


@router.post("/claim-legacy")
def claim_legacy(req: ClaimLegacyRequest, user: UserModel = Depends(get_current_user),
                 db: Session = Depends(get_db)):
    if not req.confirm:
        raise AppBusinessError(42203, "请先确认历史数据归属。", 422)
    counts = _legacy_counts(db)
    if not any(counts.values()):
        return {"code": 0, "message": "ok", "data": {"claimed": 0}}
    mapping = [
        (UserWordProgressModel, "word_progress"),
        (ReviewLogModel, "review_logs"),
        (ExamAttemptModel, "exam_attempts"),
        (WrongQuestionModel, "wrong_questions"),
        (AIStoryModel, "ai_stories"),
        (AIConversationModel, "ai_conversations"),
    ]
    for model, _ in mapping:
        db.query(model).filter(model.user_id == settings.legacy_scope).update(
            {model.user_id: user.id}, synchronize_session=False
        )
    db.add(LoginLogModel(user_id=user.id, device_id="", action="legacy_claimed",
                         detail=str(sum(counts.values())), created_at=now_ms()))
    db.commit()
    return {"code": 0, "message": "ok", "data": {"claimed": sum(counts.values()), "counts": counts}}


@router.delete("/account")
def delete_account(purge_data: bool = False, user: UserModel = Depends(get_current_user),
                   db: Session = Depends(get_db)):
    if user.role == "admin":
        raise AppBusinessError(40910, "请先由另一位管理员移交角色，再注销账号。", 409)
    user.status = "deleted"
    from datetime import UTC, datetime
    user.deleted_at = datetime.now(UTC).replace(tzinfo=None)
    db.query(AuthSessionModel).filter(AuthSessionModel.user_id == user.id).update(
        {AuthSessionModel.revoked_at: now_ms()}
    )
    if purge_data:
        for model in (UserWordProgressModel, ReviewLogModel, ExamAttemptModel, WrongQuestionModel,
                      AIStoryModel, AIConversationModel, CheckinRecordModel):
            db.query(model).filter(model.user_id == user.id).delete(synchronize_session=False)
        db.query(ScenePracticeModel).filter(ScenePracticeModel.user_id == user.id).delete(synchronize_session=False)
    db.add(LoginLogModel(user_id=user.id, device_id="", action="account_deleted",
                         detail="purge" if purge_data else "soft", created_at=now_ms()))
    db.commit()
    return {"code": 0, "message": "ok", "data": {"deleted": True, "purged": purge_data}}


# ---- light-weight administration (no commercial back office) ----

admin_router = APIRouter(prefix="/admin", tags=["Administration"])


@admin_router.get("/diagnostics")
def diagnostics(_: UserModel = Depends(require_admin), db: Session = Depends(get_db)):
    db_version = ""
    try:
        db_version = str(db.execute(text("select version()")).scalar() or "")
    except Exception:
        db_version = "sqlite"
    return {
        "code": 0, "message": "ok",
        "data": {
            "app_env": settings.app_env,
            "app_version": settings.app_version,
            "database": db.get_bind().dialect.name,
            "data_backend": data_backend_name(),
            "driver": db.get_bind().dialect.driver,
            "database_version": db_version.split(",")[0],
            "users": db.query(UserModel).filter(UserModel.status == "active").count(),
            "devices": db.query(UserDeviceModel).filter(UserDeviceModel.status == "active").count(),
            "sync_changes": db.query(SyncChangeModel).count(),
            "ai_requests": db.query(TokenUsageLogModel).count(),
            "ai_fallbacks": db.query(TokenUsageLogModel).filter(TokenUsageLogModel.is_fallback == True).count(),  # noqa: E712
        },
    }


@admin_router.get("/users")
def admin_users(_: UserModel = Depends(require_admin), db: Session = Depends(get_db)):
    users = db.query(UserModel).order_by(UserModel.created_at.desc()).limit(200).all()
    return {
        "code": 0, "message": "ok",
        "data": [
            {"id": u.id, "username": u.username, "status": u.status,
             "role": u.role, "is_admin": u.role == "admin",
             "created_at": u.created_at.isoformat() if u.created_at else None,
             "last_login": None}
            for u in users
        ],
    }


@admin_router.patch("/users/{user_id}/role")
def update_role(user_id: str, req: RoleUpdateRequest, actor: UserModel = Depends(require_admin),
                db: Session = Depends(get_db)):
    if user_id == actor.id:
        raise AppBusinessError(40910, "不能更改自己的角色。", 409)
    # Lock both accounts in a consistent order and recheck the actor after waiting.
    locked = {u.id: u for u in db.scalars(select(UserModel).where(UserModel.id.in_([actor.id, user_id]))
        .order_by(UserModel.id).with_for_update().execution_options(populate_existing=True))}
    operator = locked.get(actor.id)
    target = locked.get(user_id)
    if operator is None or operator.role != "admin" or operator.status != "active" or operator.deleted_at:
        raise AppBusinessError(40301, "需要管理员权限。", 403)
    if target is None:
        raise AppBusinessError(40401, "用户不存在。", 404)
    if target.status != "active" or target.deleted_at is not None:
        raise AppBusinessError(40910, "不能为非活动账号分配角色。", 409)
    changed = assign_role(db, target, req.role, req.reason, actor_id=actor.id, source="admin_api")
    db.commit()
    return {"code": 0, "message": "ok", "data": {"id": target.id, "role": target.role,
            "is_admin": target.role == "admin", "changed": changed}}


@admin_router.post("/users/{user_id}/disable")
def admin_disable(user_id: str, _: UserModel = Depends(require_admin), db: Session = Depends(get_db)):
    target = db.get(UserModel, user_id)
    if target is None:
        raise AppBusinessError(40401, "用户不存在。", 404)
    if target.role == "admin":
        raise AppBusinessError(40910, "请先移交管理员角色，再停用账号。", 409)
    target.status = "disabled"
    db.query(AuthSessionModel).filter(AuthSessionModel.user_id == user_id).update(
        {AuthSessionModel.revoked_at: now_ms()}
    )
    db.commit()
    return {"code": 0, "message": "ok", "data": {"disabled": True}}


@admin_router.post("/users/{user_id}/revoke-sessions")
def admin_revoke(user_id: str, _: UserModel = Depends(require_admin), db: Session = Depends(get_db)):
    db.query(AuthSessionModel).filter(AuthSessionModel.user_id == user_id).update(
        {AuthSessionModel.revoked_at: now_ms()}
    )
    db.commit()
    return {"code": 0, "message": "ok", "data": {"revoked": True}}
