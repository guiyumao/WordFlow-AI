"""V1.3: accounts, devices, sessions, sync feed, check-ins and per-user data ownership.

Revision ID: 0004
Revises: 0003
"""

from alembic import op
import sqlalchemy as sa

revision = "0004"
down_revision = "0003"
branch_labels = None
depends_on = None

MILLIS = sa.BigInteger().with_variant(sa.Integer(), "sqlite")
LEGACY = "legacy"


def _millis_column(name="created_at", nullable=False, default="0"):
    return sa.Column(name, MILLIS, nullable=nullable, server_default=default)


def upgrade() -> None:
    op.create_table(
        "users",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("username", sa.String(64), nullable=False),
        sa.Column("email", sa.String(128), nullable=True),
        sa.Column("password_hash", sa.Text(), nullable=False),
        sa.Column("status", sa.String(16), nullable=False, server_default="active"),
        sa.Column("is_admin", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("created_at", sa.DateTime(), nullable=False),
        sa.Column("updated_at", sa.DateTime(), nullable=False),
        sa.Column("deleted_at", sa.DateTime(), nullable=True),
        sa.UniqueConstraint("username", name="uq_users_username"),
        sa.UniqueConstraint("email", name="uq_users_email"),
    )
    op.create_index("ix_users_username", "users", ["username"])
    op.create_index("ix_users_email", "users", ["email"])

    op.create_table(
        "user_profiles",
        sa.Column("user_id", sa.String(36), sa.ForeignKey("users.id", ondelete="CASCADE"), primary_key=True),
        sa.Column("nickname", sa.String(64), nullable=False, server_default=""),
        sa.Column("avatar", sa.String(256), nullable=False, server_default=""),
        sa.Column("english_level", sa.String(16), nullable=False, server_default="B2"),
        sa.Column("current_goal", sa.String(128), nullable=False, server_default=""),
        sa.Column("target_exam", sa.String(32), nullable=False, server_default="CET4"),
        sa.Column("created_at", sa.DateTime(), nullable=False),
        sa.Column("updated_at", sa.DateTime(), nullable=False),
    )

    op.create_table(
        "user_settings",
        sa.Column("user_id", sa.String(36), sa.ForeignKey("users.id", ondelete="CASCADE"), primary_key=True),
        sa.Column("daily_new_word_goal", sa.Integer(), nullable=False, server_default="20"),
        sa.Column("daily_review_goal", sa.Integer(), nullable=False, server_default="60"),
        sa.Column("daily_study_minutes", sa.Integer(), nullable=False, server_default="45"),
        sa.Column("reminder_enabled", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("reminder_time", sa.String(8), nullable=False, server_default="20:00"),
        sa.Column("time_zone", sa.String(64), nullable=False, server_default="Asia/Shanghai"),
        sa.Column("preferred_language", sa.String(8), nullable=False, server_default="zh"),
        sa.Column("preferred_theme", sa.String(32), nullable=False, server_default="DEEP_BLUE"),
        sa.Column("version", sa.Integer(), nullable=False, server_default="1"),
        _millis_column("updated_at"),
    )

    op.create_table(
        "user_devices",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("user_id", sa.String(36), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False),
        sa.Column("device_id", sa.String(64), nullable=False),
        sa.Column("device_name", sa.String(128), nullable=False, server_default=""),
        sa.Column("platform", sa.String(32), nullable=False, server_default="android"),
        sa.Column("app_version", sa.String(32), nullable=False, server_default=""),
        _millis_column("first_seen_at"),
        _millis_column("last_seen_at"),
        sa.Column("status", sa.String(16), nullable=False, server_default="active"),
        sa.UniqueConstraint("user_id", "device_id", name="uq_user_device"),
    )
    op.create_index("ix_user_devices_user_id", "user_devices", ["user_id"])

    op.create_table(
        "auth_sessions",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("user_id", sa.String(36), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False),
        sa.Column("device_id", sa.String(64), nullable=False),
        sa.Column("refresh_token_hash", sa.String(64), nullable=False, server_default=""),
        sa.Column("expires_at", MILLIS, nullable=False, server_default="0"),
        _millis_column("revoked_at"),
        _millis_column("last_used_at"),
        _millis_column(),
    )
    op.create_index("ix_auth_sessions_user_id", "auth_sessions", ["user_id"])
    op.create_index("ix_auth_sessions_device_id", "auth_sessions", ["device_id"])
    op.create_index("ix_auth_sessions_refresh_token_hash", "auth_sessions", ["refresh_token_hash"])

    op.create_table(
        "login_logs",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
        sa.Column("user_id", sa.String(36), nullable=True),
        sa.Column("device_id", sa.String(64), nullable=False, server_default=""),
        sa.Column("action", sa.String(24), nullable=False),
        sa.Column("detail", sa.String(256), nullable=False, server_default=""),
        _millis_column(),
    )
    op.create_index("ix_login_logs_user_id", "login_logs", ["user_id"])
    op.create_index("ix_login_logs_action", "login_logs", ["action"])

    op.create_table(
        "checkin_records",
        sa.Column("user_id", sa.String(36), sa.ForeignKey("users.id", ondelete="CASCADE"), primary_key=True),
        sa.Column("checkin_date", sa.String(10), primary_key=True),
        _millis_column(),
        sa.Column("source_device", sa.String(64), nullable=False, server_default=""),
    )

    op.create_table(
        "sync_operations",
        sa.Column("operation_id", sa.String(64), primary_key=True),
        sa.Column("user_id", sa.String(36), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False),
        sa.Column("device_id", sa.String(64), nullable=False, server_default=""),
        sa.Column("result_json", sa.Text(), nullable=False, server_default="{}"),
        _millis_column(),
    )
    op.create_index("ix_sync_operations_user_id", "sync_operations", ["user_id"])

    op.create_table(
        "sync_changes",
        sa.Column("seq", sa.BigInteger().with_variant(sa.Integer(), "sqlite"), primary_key=True, autoincrement=True),
        sa.Column("user_id", sa.String(36), nullable=False),
        sa.Column("entity_type", sa.String(32), nullable=False),
        sa.Column("entity_id", sa.String(80), nullable=False),
        sa.Column("operation", sa.String(16), nullable=False, server_default="upsert"),
        sa.Column("version", sa.Integer(), nullable=False, server_default="1"),
        sa.Column("payload_json", sa.Text(), nullable=False, server_default="{}"),
        _millis_column(),
    )
    op.create_index("ix_sync_changes_user_id", "sync_changes", ["user_id"])
    op.create_index("ix_sync_changes_entity_type", "sync_changes", ["entity_type"])

    for table in ("user_word_progress", "review_log", "exam_attempt", "ai_story", "ai_conversation"):
        op.add_column(table, sa.Column("user_id", sa.String(36), nullable=False, server_default=LEGACY))
        op.create_index(f"ix_{table}_user_id", table, ["user_id"])

    op.add_column("exam_paper", sa.Column("owner_user_id", sa.String(36), nullable=True))
    op.create_index("ix_exam_paper_owner_user_id", "exam_paper", ["owner_user_id"])

    # Wrong questions are owned per user. Rebuild the table instead of altering a PK
    # on SQLite; every legacy row is preserved under the legacy scope.
    op.create_table(
        "user_wrong_question",
        sa.Column("user_id", sa.String(36), primary_key=True, server_default=LEGACY),
        sa.Column("question_id", sa.String(64), primary_key=True),
        sa.Column("system_id", sa.String(32), nullable=False),
        sa.Column("paper_year", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("question_type", sa.String(32), nullable=False),
        sa.Column("wrong_count", sa.Integer(), nullable=False, server_default="1"),
        sa.Column("last_user_answer", sa.Text(), nullable=False, server_default=""),
        sa.Column("ai_diagnosis", sa.Text(), nullable=False, server_default=""),
        sa.Column("is_resolved", sa.Boolean(), nullable=False, server_default=sa.false()),
        _millis_column("updated_at"),
    )
    op.create_index("ix_user_wrong_question_system_id", "user_wrong_question", ["system_id"])
    op.execute(
        "INSERT INTO user_wrong_question (user_id, question_id, system_id, paper_year, question_type,"
        " wrong_count, last_user_answer, ai_diagnosis, is_resolved, updated_at)"
        " SELECT 'legacy', question_id, system_id, paper_year, question_type, wrong_count,"
        " last_user_answer, ai_diagnosis, is_resolved, updated_at FROM wrong_question"
    )
    op.drop_table("wrong_question")

    op.execute(
        "DELETE FROM user_word_progress WHERE id IN ("
        " SELECT id FROM (SELECT id, ROW_NUMBER() OVER ("
        " PARTITION BY user_id, word_id, pack_id ORDER BY updated_at DESC, id DESC) AS rn"
        " FROM user_word_progress) ranked WHERE ranked.rn > 1)"
    )
    op.create_index(
        "uq_user_word_progress", "user_word_progress", ["user_id", "word_id", "pack_id"], unique=True
    )


def downgrade() -> None:
    op.drop_index("uq_user_word_progress", table_name="user_word_progress")
    op.create_table(
        "wrong_question",
        sa.Column("question_id", sa.String(64), primary_key=True),
        sa.Column("system_id", sa.String(32), nullable=False),
        sa.Column("paper_year", sa.Integer(), nullable=False),
        sa.Column("question_type", sa.String(32), nullable=False),
        sa.Column("wrong_count", sa.Integer(), nullable=False),
        sa.Column("last_user_answer", sa.Text(), nullable=False),
        sa.Column("ai_diagnosis", sa.Text(), nullable=False),
        sa.Column("is_resolved", sa.Boolean(), nullable=False),
        _millis_column("updated_at"),
    )
    op.execute(
        "INSERT INTO wrong_question SELECT question_id, system_id, paper_year, question_type, wrong_count,"
        " last_user_answer, ai_diagnosis, is_resolved, updated_at FROM user_wrong_question"
    )
    op.drop_table("user_wrong_question")

    op.drop_index("ix_exam_paper_owner_user_id", table_name="exam_paper")
    op.drop_column("exam_paper", "owner_user_id")
    for table in ("user_word_progress", "review_log", "exam_attempt", "ai_story", "ai_conversation"):
        op.drop_index(f"ix_{table}_user_id", table_name=table)
        op.drop_column(table, "user_id")

    for table in ("sync_changes", "sync_operations", "checkin_records", "login_logs", "auth_sessions",
                  "user_devices", "user_settings", "user_profiles", "users"):
        op.drop_table(table)
