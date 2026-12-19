from fastapi import Depends
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.orm import Session

from app.core.exceptions import AppBusinessError
from app.core.security import InvalidToken, jwt_decode
from app.database.session import get_db
from app.models.all_models import UserModel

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
    user = db.get(UserModel, claims.get("sub"))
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


def require_admin(user: UserModel = Depends(get_current_user)) -> UserModel:
    if not user.is_admin:
        raise AppBusinessError(40301, "需要管理员权限。", 403)
    return user
