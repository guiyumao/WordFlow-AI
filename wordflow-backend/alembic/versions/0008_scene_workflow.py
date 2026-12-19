"""Staff scene drafts, immutable published snapshots and editorial audit events."""
from alembic import op
import sqlalchemy as sa

revision = "0008"
down_revision = "0007"
branch_labels = None
depends_on = None


def upgrade():
    op.create_table("editorial_scenes",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("phrase_key", sa.String(160), nullable=False, unique=True),
        sa.Column("content", sa.JSON(), nullable=False),
        sa.Column("search_text", sa.Text(), nullable=False),
        sa.Column("status", sa.String(16), nullable=False),
        sa.Column("revision", sa.Integer(), nullable=False),
        sa.Column("author_id", sa.String(36), sa.ForeignKey("users.id"), nullable=False),
        sa.Column("submitter_id", sa.String(36), sa.ForeignKey("users.id")),
        sa.Column("reason", sa.Text(), nullable=False),
        sa.Column("published_version", sa.Integer(), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False))
    op.create_table("editorial_releases",
        sa.Column("scene_id", sa.Integer(), sa.ForeignKey("editorial_scenes.id"), primary_key=True),
        sa.Column("version", sa.Integer(), primary_key=True),
        sa.Column("content", sa.JSON(), nullable=False),
        sa.Column("search_text", sa.Text(), nullable=False),
        sa.Column("publisher_id", sa.String(36), sa.ForeignKey("users.id"), nullable=False),
        sa.Column("published_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("restored_from", sa.Integer()))
    op.create_table("editorial_scene_audit",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("scene_id", sa.Integer(), sa.ForeignKey("editorial_scenes.id"), nullable=False),
        sa.Column("action", sa.String(16), nullable=False),
        sa.Column("actor_id", sa.String(36), sa.ForeignKey("users.id"), nullable=False),
        sa.Column("from_status", sa.String(16)),
        sa.Column("to_status", sa.String(16), nullable=False),
        sa.Column("from_version", sa.Integer(), nullable=False),
        sa.Column("to_version", sa.Integer(), nullable=False),
        sa.Column("revision", sa.Integer(), nullable=False),
        sa.Column("reason", sa.Text(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False))
    op.create_index("ix_editorial_scene_audit_scene_id", "editorial_scene_audit", ["scene_id"])


def downgrade():
    op.drop_index("ix_editorial_scene_audit_scene_id", table_name="editorial_scene_audit")
    op.drop_table("editorial_scene_audit")
    op.drop_table("editorial_releases")
    op.drop_table("editorial_scenes")
