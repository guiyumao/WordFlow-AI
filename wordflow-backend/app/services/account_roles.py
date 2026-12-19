"""Apply a single role mutation and its audit row within the caller's transaction."""
from sqlalchemy.orm import Session

from app.core.roles import ROLES
from app.models.all_models import AccountRoleAuditModel, UserModel


def assign_role(db: Session, target: UserModel, role: str, reason: str, *,
                actor_id: str | None, source: str) -> bool:
    if role not in ROLES or not 1 <= len(reason.strip()) <= 200:
        raise ValueError("Invalid role or reason")
    previous = target.role
    if previous == role:
        return False
    target.role = role
    target.is_admin = role == "admin"  # compatibility with legacy Android clients
    db.add(AccountRoleAuditModel(actor_id=actor_id, subject_id=target.id, source=source,
        previous_role=previous, new_role=role, reason=reason.strip()))
    return True
