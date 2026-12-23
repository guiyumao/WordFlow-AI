"""P16: cloud sentences & word notes (tombstone deletes) for Web browsing and sync."""
from alembic import op
import sqlalchemy as sa

revision = "0010"
down_revision = "0009"
branch_labels = None
depends_on = None


def upgrade():
    op.create_table(
        "user_saved_sentence",
        sa.Column("id", sa.String(64), primary_key=True),
        sa.Column("user_id", sa.String(36), nullable=False, server_default="legacy"),
        sa.Column("word_id", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("pack_id", sa.String(32), nullable=False, server_default=""),
        sa.Column("word_text", sa.String(128), nullable=False, server_default=""),
        sa.Column("sentence_en", sa.Text(), nullable=False, server_default=""),
        sa.Column("sentence_zh", sa.Text(), nullable=False, server_default=""),
        sa.Column("created_at", sa.BigInteger(), nullable=False, server_default="0"),
        sa.Column("updated_at", sa.BigInteger(), nullable=False, server_default="0"),
        sa.Column("deleted_at", sa.BigInteger(), nullable=False, server_default="0"),
    )
    op.create_index("ix_user_saved_sentence_user_id", "user_saved_sentence", ["user_id"])
    op.create_index("ix_user_saved_sentence_updated_at", "user_saved_sentence", ["user_id", "updated_at"])

    op.create_table(
        "user_word_note",
        sa.Column("id", sa.String(64), primary_key=True),
        sa.Column("user_id", sa.String(36), nullable=False, server_default="legacy"),
        sa.Column("word_id", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("pack_id", sa.String(32), nullable=False, server_default=""),
        sa.Column("word_text", sa.String(128), nullable=False, server_default=""),
        sa.Column("content", sa.Text(), nullable=False, server_default=""),
        sa.Column("updated_at", sa.BigInteger(), nullable=False, server_default="0"),
        sa.Column("deleted_at", sa.BigInteger(), nullable=False, server_default="0"),
        sa.UniqueConstraint("user_id", "word_id", "pack_id", name="uq_user_word_note"),
    )
    op.create_index("ix_user_word_note_user_id", "user_word_note", ["user_id"])
    op.create_index("ix_user_word_note_updated_at", "user_word_note", ["user_id", "updated_at"])


def downgrade():
    op.drop_index("ix_user_word_note_updated_at", table_name="user_word_note")
    op.drop_index("ix_user_word_note_user_id", table_name="user_word_note")
    op.drop_table("user_word_note")
    op.drop_index("ix_user_saved_sentence_updated_at", table_name="user_saved_sentence")
    op.drop_index("ix_user_saved_sentence_user_id", table_name="user_saved_sentence")
    op.drop_table("user_saved_sentence")