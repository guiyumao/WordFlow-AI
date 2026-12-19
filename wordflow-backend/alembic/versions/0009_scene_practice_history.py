"""Shared Web/Android practice history without changes to reviews or FSRS."""
from alembic import op
import sqlalchemy as sa

revision = "0009"
down_revision = "0008"
branch_labels = None
depends_on = None


def upgrade():
    op.create_table(
        "scene_practice_events",
        sa.Column("user_id", sa.String(36), sa.ForeignKey("users.id", ondelete="CASCADE"), primary_key=True),
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("scene_key", sa.String(128), nullable=False),
        sa.Column("target", sa.String(128), nullable=False),
        sa.Column("phrase", sa.String(160), nullable=False),
        sa.Column("first_independent", sa.Boolean(), nullable=False),
        sa.Column("second_independent", sa.Boolean(), nullable=False),
        sa.Column("completed_at", sa.BigInteger(), nullable=False),
        sa.Column("platform", sa.String(32), nullable=False),
    )
    op.create_index("ix_scene_practice_user_time", "scene_practice_events", ["user_id", "completed_at", "id"])


def downgrade():
    op.drop_index("ix_scene_practice_user_time", table_name="scene_practice_events")
    op.drop_table("scene_practice_events")
