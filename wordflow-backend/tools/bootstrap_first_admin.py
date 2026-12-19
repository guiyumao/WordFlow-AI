"""One-off local operator action for an existing account; never executed during startup."""
import argparse

from sqlalchemy import select, text
from app.database.session import SessionLocal
from app.models.all_models import UserModel
from app.services.account_roles import assign_role


def bootstrap(db, username: str, reason: str) -> None:
    dialect = db.get_bind().dialect.name
    if dialect == "postgresql":
        db.execute(text("LOCK TABLE users IN SHARE ROW EXCLUSIVE MODE"))
    elif dialect == "sqlite":
        db.execute(text("BEGIN IMMEDIATE"))
    else:
        raise ValueError("Unsupported database")
    exists = db.scalar(select(UserModel.id).where(UserModel.role == "admin", UserModel.status == "active",
                                               UserModel.deleted_at.is_(None)).limit(1))
    if exists is not None:
        raise ValueError("An active administrator already exists; use the role administration API.")
    target = db.scalar(select(UserModel).where(UserModel.username == username, UserModel.status == "active",
                                               UserModel.deleted_at.is_(None)))
    if target is None:
        raise ValueError("Register the intended user first; an exact existing username is required.")
    assign_role(db, target, "admin", reason, actor_id=None, source="operator")
    db.commit()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--username", required=True)
    parser.add_argument("--reason", required=True)
    args = parser.parse_args()
    with SessionLocal() as session:
        try:
            bootstrap(session, args.username, args.reason)
        except ValueError as exc:
            parser.exit(2, str(exc) + "\n")
        print("Assigned initial administrator role. Audit record saved.")
