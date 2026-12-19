"""Add server-owned roles while preserving existing administrators."""
from alembic import op
import sqlalchemy as sa

revision = "0007"
down_revision = "0006"
branch_labels = None
depends_on = None


def upgrade():
    op.add_column("users", sa.Column("role", sa.String(20),
        sa.CheckConstraint("role IN ('student','content_editor','reviewer','admin')", name="ck_users_role"),
        nullable=False, server_default="student"))
    users = sa.table("users", sa.column("role", sa.String), sa.column("is_admin", sa.Boolean))
    op.execute(users.update().where(users.c.is_admin.is_(True)).values(role="admin"))
    op.create_table("account_role_audit",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("actor_id", sa.String(36), nullable=True),
        sa.Column("subject_id", sa.String(36), nullable=False),
        sa.Column("previous_role", sa.String(20), nullable=False),
        sa.Column("new_role", sa.String(20), nullable=False),
        sa.Column("source", sa.String(20), nullable=False),
        sa.Column("reason", sa.String(200), nullable=False),
        sa.Column("created_at", sa.DateTime(), nullable=False))


def downgrade():
    op.drop_table("account_role_audit")
    op.drop_column("users", "role")
