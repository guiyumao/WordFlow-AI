"""V2.1: coaching tables — graded evidence, immersion challenges, challenge turns.

Revision ID: 0005
Revises: 0004
"""

from alembic import op
import sqlalchemy as sa

revision = "0005"
down_revision = "0004"
branch_labels = None
depends_on = None

MILLIS = sa.BigInteger().with_variant(sa.Integer(), "sqlite")
LEGACY = "legacy"


def upgrade() -> None:
    op.create_table(
        "mastery_evidence",
        sa.Column("id", sa.String(64), primary_key=True),
        sa.Column("user_id", sa.String(36), nullable=False, server_default=LEGACY),
        sa.Column("word_id", sa.Integer(), nullable=False),
        sa.Column("word_text", sa.String(128), nullable=False, server_default=""),
        sa.Column("dimension", sa.String(16), nullable=False),
        sa.Column("outcome", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("hint_used", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("answered_text", sa.String(256), nullable=False, server_default=""),
        sa.Column("detail", sa.Text(), nullable=False, server_default="{}"),
        sa.Column("created_at", MILLIS, nullable=False, server_default="0"),
    )
    op.create_index("ix_mastery_evidence_user_id", "mastery_evidence", ["user_id"])
    op.create_index("ix_mastery_evidence_word_id", "mastery_evidence", ["word_id"])
    op.create_index("ix_mastery_evidence_word_text", "mastery_evidence", ["word_text"])
    op.create_index("ix_mastery_evidence_dimension", "mastery_evidence", ["dimension"])

    op.create_table(
        "scene_challenge",
        sa.Column("id", sa.String(64), primary_key=True),
        sa.Column("user_id", sa.String(36), nullable=False, server_default=LEGACY),
        sa.Column("scenario", sa.String(32), nullable=False),
        sa.Column("role_name", sa.String(64), nullable=False, server_default=""),
        sa.Column("place", sa.String(64), nullable=False, server_default=""),
        sa.Column("cefr_level", sa.String(8), nullable=False, server_default="B1"),
        sa.Column("target_words_json", sa.Text(), nullable=False, server_default="[]"),
        sa.Column("tasks_json", sa.Text(), nullable=False, server_default="[]"),
        sa.Column("status", sa.String(16), nullable=False, server_default="active"),
        sa.Column("created_at", MILLIS, nullable=False, server_default="0"),
        sa.Column("finished_at", MILLIS, nullable=False, server_default="0"),
    )
    op.create_index("ix_scene_challenge_user_id", "scene_challenge", ["user_id"])

    op.create_table(
        "scene_challenge_turn",
        sa.Column("id", sa.String(64), primary_key=True),
        sa.Column("challenge_id", sa.String(64), nullable=False),
        sa.Column("sender", sa.String(8), nullable=False, server_default="USER"),
        sa.Column("text", sa.Text(), nullable=False, server_default=""),
        sa.Column("evaluation_json", sa.Text(), nullable=False, server_default="{}"),
        sa.Column("created_at", MILLIS, nullable=False, server_default="0"),
        sa.ForeignKeyConstraint(["challenge_id"], ["scene_challenge.id"], ondelete="CASCADE"),
    )
    op.create_index("ix_scene_challenge_turn_challenge_id", "scene_challenge_turn",
                    ["challenge_id"])


def downgrade() -> None:
    op.drop_table("scene_challenge_turn")
    op.drop_table("scene_challenge")
    op.drop_table("mastery_evidence")
