from datetime import UTC, datetime

from sqlalchemy import (
    BigInteger,
    CheckConstraint,
    Boolean,
    DateTime,
    Float,
    ForeignKey,
    Integer,
    String,
    Text,
    UniqueConstraint,
)
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.database.base import Base

MILLIS = BigInteger().with_variant(Integer, "sqlite")
LEGACY_SCOPE = "legacy"


def utc_timestamp():
    return datetime.now(UTC).replace(tzinfo=None)


class UserModel(Base):
    """Account identity. Personal rows in the learning tables carry its id."""

    __tablename__ = "users"

    id: Mapped[str] = mapped_column(String(36), primary_key=True)
    username: Mapped[str] = mapped_column(String(64), unique=True, index=True)
    email: Mapped[str | None] = mapped_column(String(128), unique=True, nullable=True)
    password_hash: Mapped[str] = mapped_column(Text)
    status: Mapped[str] = mapped_column(String(16), default="active")
    is_admin: Mapped[bool] = mapped_column(Boolean, default=False)
    role: Mapped[str] = mapped_column(String(20), CheckConstraint(
        "role IN ('student','content_editor','reviewer','admin')", name="ck_users_role"),
        default="student", server_default="student")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utc_timestamp)
    updated_at: Mapped[datetime] = mapped_column(DateTime, default=utc_timestamp)
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime, nullable=True)


class AccountRoleAuditModel(Base):
    """Append-only through the application; keep actor/subject IDs even after deletion."""
    __tablename__ = "account_role_audit"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    actor_id: Mapped[str | None] = mapped_column(String(36), nullable=True)
    subject_id: Mapped[str] = mapped_column(String(36))
    previous_role: Mapped[str] = mapped_column(String(20))
    new_role: Mapped[str] = mapped_column(String(20))
    source: Mapped[str] = mapped_column(String(20))
    reason: Mapped[str] = mapped_column(String(200))
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utc_timestamp)


class UserProfileModel(Base):
    __tablename__ = "user_profiles"

    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    nickname: Mapped[str] = mapped_column(String(64), default="")
    avatar: Mapped[str] = mapped_column(String(256), default="")
    english_level: Mapped[str] = mapped_column(String(16), default="B2")
    current_goal: Mapped[str] = mapped_column(String(128), default="")
    target_exam: Mapped[str] = mapped_column(String(32), default="CET4")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utc_timestamp)
    updated_at: Mapped[datetime] = mapped_column(DateTime, default=utc_timestamp)


class UserSettingsModel(Base):
    """Cross-device preferences. Device-only settings stay in Android SharedPreferences."""

    __tablename__ = "user_settings"

    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    daily_new_word_goal: Mapped[int] = mapped_column(Integer, default=20)
    daily_review_goal: Mapped[int] = mapped_column(Integer, default=60)
    daily_study_minutes: Mapped[int] = mapped_column(Integer, default=45)
    reminder_enabled: Mapped[bool] = mapped_column(Boolean, default=False)
    reminder_time: Mapped[str] = mapped_column(String(8), default="20:00")
    time_zone: Mapped[str] = mapped_column(String(64), default="Asia/Shanghai")
    preferred_language: Mapped[str] = mapped_column(String(8), default="zh")
    preferred_theme: Mapped[str] = mapped_column(String(32), default="DEEP_BLUE")
    version: Mapped[int] = mapped_column(Integer, default=1)
    updated_at: Mapped[int] = mapped_column(MILLIS, default=0)


class UserDeviceModel(Base):
    __tablename__ = "user_devices"
    __table_args__ = (UniqueConstraint("user_id", "device_id", name="uq_user_device"),)

    id: Mapped[str] = mapped_column(String(36), primary_key=True)
    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    device_id: Mapped[str] = mapped_column(String(64))
    device_name: Mapped[str] = mapped_column(String(128), default="")
    platform: Mapped[str] = mapped_column(String(32), default="android")
    app_version: Mapped[str] = mapped_column(String(32), default="")
    first_seen_at: Mapped[int] = mapped_column(MILLIS, default=0)
    last_seen_at: Mapped[int] = mapped_column(MILLIS, default=0)
    status: Mapped[str] = mapped_column(String(16), default="active")


class AuthSessionModel(Base):
    """One login session per device. Only a hash of the refresh token is stored."""

    __tablename__ = "auth_sessions"

    id: Mapped[str] = mapped_column(String(36), primary_key=True)
    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    device_id: Mapped[str] = mapped_column(String(64), index=True)
    refresh_token_hash: Mapped[str] = mapped_column(String(64), index=True)
    expires_at: Mapped[int] = mapped_column(MILLIS)
    revoked_at: Mapped[int] = mapped_column(MILLIS, default=0, server_default="0")
    last_used_at: Mapped[int] = mapped_column(MILLIS, default=0)
    created_at: Mapped[int] = mapped_column(MILLIS, default=0)


class LoginLogModel(Base):
    __tablename__ = "login_logs"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[str | None] = mapped_column(String(36), nullable=True, index=True)
    device_id: Mapped[str] = mapped_column(String(64), default="")
    action: Mapped[str] = mapped_column(String(24), index=True)
    detail: Mapped[str] = mapped_column(String(256), default="")
    created_at: Mapped[int] = mapped_column(MILLIS, default=0)


class CheckinRecordModel(Base):
    """Unique per (user, calendar date) so two devices cannot double-check-in."""

    __tablename__ = "checkin_records"

    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    checkin_date: Mapped[str] = mapped_column(String(10), primary_key=True)
    created_at: Mapped[int] = mapped_column(MILLIS, default=0)
    source_device: Mapped[str] = mapped_column(String(64), default="")


class SyncOperationModel(Base):
    """Idempotency ledger for push batches."""

    __tablename__ = "sync_operations"

    operation_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    device_id: Mapped[str] = mapped_column(String(64), default="")
    result_json: Mapped[str] = mapped_column(Text, default="{}")
    created_at: Mapped[int] = mapped_column(MILLIS, default=0)


class SyncChangeModel(Base):
    """Append-only change feed used by pull/bootstrap cursors."""

    __tablename__ = "sync_changes"

    seq: Mapped[int] = mapped_column(
        BigInteger().with_variant(Integer, "sqlite"), primary_key=True, autoincrement=True
    )
    user_id: Mapped[str] = mapped_column(String(36), index=True)
    entity_type: Mapped[str] = mapped_column(String(32), index=True)
    entity_id: Mapped[str] = mapped_column(String(80))
    operation: Mapped[str] = mapped_column(String(16))
    version: Mapped[int] = mapped_column(Integer, default=1)
    payload_json: Mapped[str] = mapped_column(Text, default="{}")
    created_at: Mapped[int] = mapped_column(MILLIS, default=0)


class UserWordProgressModel(Base):
    __tablename__ = "user_word_progress"
    __table_args__ = (UniqueConstraint("user_id", "word_id", "pack_id", name="uq_user_word_progress"),)

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[str] = mapped_column(String(36), index=True, default=LEGACY_SCOPE)
    word_id: Mapped[int] = mapped_column(Integer, index=True)
    word_text: Mapped[str] = mapped_column(String(128), default="")
    pack_id: Mapped[str] = mapped_column(String(32), index=True)
    is_in_wordbook: Mapped[bool] = mapped_column(Boolean, default=False)
    is_favorite: Mapped[bool] = mapped_column(Boolean, default=False)
    mastery_level: Mapped[int] = mapped_column(Integer, default=0)
    fsrs_state: Mapped[int] = mapped_column(Integer, default=0)
    difficulty: Mapped[float] = mapped_column(Float, default=5.0)
    stability: Mapped[float] = mapped_column(Float, default=0.0)
    reps: Mapped[int] = mapped_column(Integer, default=0)
    lapses: Mapped[int] = mapped_column(Integer, default=0)
    last_review_at: Mapped[int] = mapped_column(MILLIS, default=0)
    due_at: Mapped[int] = mapped_column(MILLIS, default=0)
    updated_at: Mapped[int] = mapped_column(MILLIS, default=0)


class ReviewLogModel(Base):
    __tablename__ = "review_log"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[str] = mapped_column(String(36), index=True, default=LEGACY_SCOPE)
    progress_id: Mapped[str] = mapped_column(String(64), index=True)
    rating: Mapped[int] = mapped_column(Integer)
    state_before: Mapped[int] = mapped_column(Integer)
    stability_before: Mapped[float] = mapped_column(Float)
    difficulty_before: Mapped[float] = mapped_column(Float)
    elapsed_days: Mapped[float] = mapped_column(Float)
    scheduled_days: Mapped[float] = mapped_column(Float)
    review_duration_ms: Mapped[int] = mapped_column(Integer)
    reviewed_at: Mapped[int] = mapped_column(MILLIS, index=True)
    voided_at: Mapped[int] = mapped_column(MILLIS, default=0, server_default="0")


class MasteryEvidenceModel(Base):
    """One graded attempt on one skill dimension of one word.

    FSRS owns *when* the card comes back; this table owns *what the learner can actually
    do* with the word. Keeping them separate is what stops a night of repetition from
    looking like mastery: a level is only granted when the dimension was demonstrated
    across more than one day and without a hint.
    """

    __tablename__ = "mastery_evidence"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[str] = mapped_column(String(36), index=True, default=LEGACY_SCOPE)
    word_id: Mapped[int] = mapped_column(Integer, index=True)
    word_text: Mapped[str] = mapped_column(String(128), default="", index=True)
    dimension: Mapped[str] = mapped_column(String(16), index=True)
    outcome: Mapped[bool] = mapped_column(Boolean, default=False)
    hint_used: Mapped[bool] = mapped_column(Boolean, default=False)
    answered_text: Mapped[str] = mapped_column(String(256), default="")
    detail: Mapped[str] = mapped_column(Text, default="{}")
    attempt_id: Mapped[str] = mapped_column(String(64), default="", index=True)
    answered_at: Mapped[int] = mapped_column(MILLIS, default=0)
    created_at: Mapped[int] = mapped_column(MILLIS, default=0)


class SceneChallengeModel(Base):
    """A generated immersion task built around words the learner just met."""

    __tablename__ = "scene_challenge"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[str] = mapped_column(String(36), index=True, default=LEGACY_SCOPE)
    scenario: Mapped[str] = mapped_column(String(32))
    role_name: Mapped[str] = mapped_column(String(64), default="")
    place: Mapped[str] = mapped_column(String(64), default="")
    cefr_level: Mapped[str] = mapped_column(String(8), default="B1")
    target_words_json: Mapped[str] = mapped_column(Text, default="[]")
    tasks_json: Mapped[str] = mapped_column(Text, default="[]")
    status: Mapped[str] = mapped_column(String(16), default="active")
    created_at: Mapped[int] = mapped_column(MILLIS, default=0)
    finished_at: Mapped[int] = mapped_column(MILLIS, default=0)


class SceneChallengeTurnModel(Base):
    __tablename__ = "scene_challenge_turn"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    challenge_id: Mapped[str] = mapped_column(
        ForeignKey("scene_challenge.id", ondelete="CASCADE"), index=True
    )
    sender: Mapped[str] = mapped_column(String(8), default="USER")
    text: Mapped[str] = mapped_column(Text, default="")
    evaluation_json: Mapped[str] = mapped_column(Text, default="{}")
    created_at: Mapped[int] = mapped_column(MILLIS, default=0)


class AIResponseCacheModel(Base):
    __tablename__ = "ai_response_cache"

    cache_key: Mapped[str] = mapped_column(String(128), primary_key=True)
    task_type: Mapped[str] = mapped_column(String(64), index=True)
    response_json: Mapped[str] = mapped_column(Text)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utc_timestamp)


class TokenUsageLogModel(Base):
    __tablename__ = "token_usage_log"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    task_type: Mapped[str] = mapped_column(String(64), index=True)
    model_name: Mapped[str] = mapped_column(String(64))
    prompt_tokens: Mapped[int] = mapped_column(Integer, default=0)
    completion_tokens: Mapped[int] = mapped_column(Integer, default=0)
    is_fallback: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utc_timestamp)


class AIStoryModel(Base):
    __tablename__ = "ai_story"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[str] = mapped_column(String(36), index=True, default=LEGACY_SCOPE)
    pack_id: Mapped[str] = mapped_column(String(32))
    theme: Mapped[str] = mapped_column(String(128))
    cefr_level: Mapped[str] = mapped_column(String(8))
    target_words_json: Mapped[str] = mapped_column(Text)
    content_en: Mapped[str] = mapped_column(Text)
    sentences_json: Mapped[str] = mapped_column(Text)
    quiz_json: Mapped[str] = mapped_column(Text)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utc_timestamp)


class AIConversationModel(Base):
    __tablename__ = "ai_conversation"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[str] = mapped_column(String(36), index=True, default=LEGACY_SCOPE)
    scenario: Mapped[str] = mapped_column(String(64))
    role_name: Mapped[str] = mapped_column(String(64))
    cefr_level: Mapped[str] = mapped_column(String(8))
    target_words_json: Mapped[str] = mapped_column(Text, default="[]")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utc_timestamp)
    messages: Mapped[list["AIConversationMessageModel"]] = relationship(
        back_populates="conversation", cascade="all, delete-orphan",
        order_by="AIConversationMessageModel.created_at",
    )


class AIConversationMessageModel(Base):
    __tablename__ = "ai_conversation_message"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    conversation_id: Mapped[str] = mapped_column(ForeignKey("ai_conversation.id", ondelete="CASCADE"), index=True)
    sender: Mapped[str] = mapped_column(String(16))
    content: Mapped[str] = mapped_column(Text)
    correction_json: Mapped[str] = mapped_column(Text, default="{}")
    better_expression: Mapped[str] = mapped_column(Text, default="")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utc_timestamp)
    conversation: Mapped[AIConversationModel] = relationship(back_populates="messages")


class ExamPaperModel(Base):
    __tablename__ = "exam_paper"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    # NULL means a shared official/public paper; a user id marks a private import.
    owner_user_id: Mapped[str | None] = mapped_column(String(36), index=True, nullable=True)
    system_id: Mapped[str] = mapped_column(String(32), index=True)
    year: Mapped[int] = mapped_column(Integer, index=True)
    month: Mapped[int] = mapped_column(Integer, default=12)
    paper_no: Mapped[int] = mapped_column(Integer, default=1)
    title: Mapped[str] = mapped_column(String(256))
    source_type: Mapped[str] = mapped_column(String(32), default="OFFICIAL_PAST_PAPER")
    duration_min: Mapped[int] = mapped_column(Integer, default=120)
    total_score: Mapped[float] = mapped_column(Float, default=100.0)
    payload_json: Mapped[str] = mapped_column(Text)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utc_timestamp)


class ExamAttemptModel(Base):
    __tablename__ = "exam_attempt"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[str] = mapped_column(String(36), index=True, default=LEGACY_SCOPE)
    paper_id: Mapped[str] = mapped_column(String(64), index=True)
    mode: Mapped[str] = mapped_column(String(32))
    objective_score: Mapped[float] = mapped_column(Float, default=0.0)
    subjective_est_score: Mapped[float] = mapped_column(Float, default=0.0)
    elapsed_sec: Mapped[int] = mapped_column(Integer, default=0)
    answers_json: Mapped[str] = mapped_column(Text, default="{}")
    submitted_at: Mapped[int] = mapped_column(MILLIS, default=0)


class WrongQuestionModel(Base):
    """Owned per user: the same official question id is wrong for many users."""

    __tablename__ = "user_wrong_question"

    user_id: Mapped[str] = mapped_column(String(36), primary_key=True, default=LEGACY_SCOPE)
    question_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    system_id: Mapped[str] = mapped_column(String(32), index=True)
    paper_year: Mapped[int] = mapped_column(Integer, default=0)
    question_type: Mapped[str] = mapped_column(String(32))
    wrong_count: Mapped[int] = mapped_column(Integer, default=1)
    last_user_answer: Mapped[str] = mapped_column(Text, default="")
    ai_diagnosis: Mapped[str] = mapped_column(Text, default="")
    is_resolved: Mapped[bool] = mapped_column(Boolean, default=False)
    updated_at: Mapped[int] = mapped_column(MILLIS, default=0)


class UserSavedSentenceModel(Base):
    """句库：用户收藏的例句（云端副本，对应 Android saved_sentence 表）。

    删除用 deleted_at 墓碑保留，供多端同步删除；Web 浏览只展示未删除记录。
    """

    __tablename__ = "user_saved_sentence"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[str] = mapped_column(String(36), index=True, default=LEGACY_SCOPE)
    word_id: Mapped[int] = mapped_column(Integer, default=0)
    pack_id: Mapped[str] = mapped_column(String(32), default="")
    word_text: Mapped[str] = mapped_column(String(128), default="")
    sentence_en: Mapped[str] = mapped_column(Text, default="")
    sentence_zh: Mapped[str] = mapped_column(Text, default="")
    created_at: Mapped[int] = mapped_column(MILLIS, default=0)
    updated_at: Mapped[int] = mapped_column(MILLIS, default=0)
    deleted_at: Mapped[int] = mapped_column(MILLIS, default=0)


class UserWordNoteModel(Base):
    """学习笔记：每用户每词一条（对应 Android word_note 表），删除用墓碑保留。"""

    __tablename__ = "user_word_note"
    __table_args__ = (
        UniqueConstraint("user_id", "word_id", "pack_id", name="uq_user_word_note"),
    )

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[str] = mapped_column(String(36), index=True, default=LEGACY_SCOPE)
    word_id: Mapped[int] = mapped_column(Integer, default=0)
    pack_id: Mapped[str] = mapped_column(String(32), default="")
    word_text: Mapped[str] = mapped_column(String(128), default="")
    content: Mapped[str] = mapped_column(Text, default="")
    updated_at: Mapped[int] = mapped_column(MILLIS, default=0)
    deleted_at: Mapped[int] = mapped_column(MILLIS, default=0)
