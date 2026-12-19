import time
from fastapi import Depends
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.orm import Session

from app.core.exceptions import AppBusinessError
from app.core.security import InvalidToken, jwt_decode
from app.database.session import get_db
from app.core.roles import ROLES
from app.models.all_models import AuthSessionModel, UserModel

bearer = HTTPBearer(auto_error=False)


def get_current_user(
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer),
    db: Session = Depends(get_db),
) -> UserModel:
    if credentials is None or credentials.scheme.lower() != "bearer":
        raise AppBusinessError(40101, "请先登录账号。", 401)
    try:
        claims = jwt_decode(credentials.credentials, expected_kind="access")
    except InvalidToken as exc:
        raise AppBusinessError(40102, "登录状态已失效，请重新登录。", 401) from exc
    login = db.get(AuthSessionModel, claims.get("sid"))
    if (login is None or login.user_id != claims.get("sub") or login.device_id != claims.get("dev")
            or login.revoked_at or login.expires_at <= int(time.time() * 1000)):
        raise AppBusinessError(40102, "登录已失效，请重新登录。", 401)
    user = db.get(UserModel, login.user_id)
    if user is None or user.status != "active" or user.deleted_at is not None:
        raise AppBusinessError(40103, "账号不可用，请重新登录。", 401)
    return user


def get_current_device(credentials: HTTPAuthorizationCredentials | None = Depends(bearer)) -> str:
    if credentials is None:
        raise AppBusinessError(40101, "请先登录账号。", 401)
    try:
        return str(jwt_decode(credentials.credentials, expected_kind="access").get("dev", ""))
    except InvalidToken as exc:
        raise AppBusinessError(40102, "登录状态已失效，请重新登录。", 401) from exc


def require_roles(*roles: str):
    allowed = frozenset(roles)
    if not allowed or not allowed <= ROLES:
        raise ValueError("An explicit set of valid WordFlow roles is required")

    def guard(user: UserModel = Depends(get_current_user)) -> UserModel:
        if user.role not in allowed:
            raise AppBusinessError(40301, "当前账号没有此操作权限。", 403)
        return user
    return guard


require_admin = require_roles("admin")
