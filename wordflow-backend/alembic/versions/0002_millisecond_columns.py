"""Support millisecond timestamps on PostgreSQL."""

from alembic import op
import sqlalchemy as sa

revision = "0002"
down_revision = "0001"
branch_labels = None
depends_on = None

TIMESTAMP_COLUMNS = {
    "user_word_progress": ("last_review_at", "due_at", "updated_at"),
    "review_log": ("reviewed_at",),
    "exam_attempt": ("submitted_at",),
    "wrong_question": ("updated_at",),
}


def upgrade() -> None:
    if op.get_context().dialect.name == "postgresql":
        for table, names in TIMESTAMP_COLUMNS.items():
            for name in names:
                op.alter_column(table, name, existing_type=sa.Integer(), type_=sa.BigInteger())


def downgrade() -> None:
    if op.get_context().dialect.name == "postgresql":
        for table, names in TIMESTAMP_COLUMNS.items():
            for name in names:
                op.alter_column(table, name, existing_type=sa.BigInteger(), type_=sa.Integer())
