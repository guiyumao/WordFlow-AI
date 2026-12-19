"""V2.1: per-attempt identity for coaching evidence.

Revision ID: 0006
Revises: 0005

A time window cannot tell a retry from a second real answer: three offline spelling
rounds flushed together look identical inside ten seconds, so the learner lost records.
Each answer now carries an ``attempt_id`` created on the device; a retry keeps the same
id and is ignored, a new answer gets a new id and is stored. ``answered_at`` keeps the
time the learner actually answered instead of the time the server received it.
"""

from alembic import op
import sqlalchemy as sa

revision = "0006"
down_revision = "0005"
branch_labels = None
depends_on = None

MILLIS = sa.BigInteger().with_variant(sa.Integer(), "sqlite")


def upgrade() -> None:
    op.add_column(
        "mastery_evidence",
        sa.Column("attempt_id", sa.String(64), nullable=False, server_default=""),
    )
    op.add_column(
        "mastery_evidence",
        sa.Column("answered_at", MILLIS, nullable=False, server_default="0"),
    )
    # Only real attempts are unique; rows written before this migration have an empty
    # attempt_id and must not collide with each other.
    op.create_index(
        "uq_mastery_attempt",
        "mastery_evidence",
        ["user_id", "attempt_id"],
        unique=True,
        sqlite_where=sa.text("attempt_id <> ''"),
        postgresql_where=sa.text("attempt_id <> ''"),
    )


def downgrade() -> None:
    op.drop_index("uq_mastery_attempt", table_name="mastery_evidence")
    op.drop_column("mastery_evidence", "answered_at")
    op.drop_column("mastery_evidence", "attempt_id")
