"""Record undo timestamps for already synchronized reviews."""

from alembic import op
import sqlalchemy as sa

revision = "0003"
down_revision = "0002"
branch_labels = None
depends_on = None


def upgrade() -> None:
    millis = sa.BigInteger().with_variant(sa.Integer(), "sqlite")
    op.add_column("review_log", sa.Column("voided_at", millis, nullable=False, server_default="0"))


def downgrade() -> None:
    with op.batch_alter_table("review_log") as table:
        table.drop_column("voided_at")
