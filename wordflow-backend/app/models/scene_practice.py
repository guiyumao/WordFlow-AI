"""User-scoped, append-only scene history; deliberately separate from FSRS."""
from sqlalchemy import BigInteger, Boolean, ForeignKey, Index, String
from sqlalchemy.orm import Mapped, mapped_column

from app.database.base import Base


class ScenePracticeModel(Base):
    __tablename__ = "scene_practice_events"
    __table_args__ = (Index("ix_scene_practice_user_time", "user_id", "completed_at", "id"),)

    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    id: Mapped[str] = mapped_column(String(36), primary_key=True)
    scene_key: Mapped[str] = mapped_column(String(128))
    target: Mapped[str] = mapped_column(String(128))
    phrase: Mapped[str] = mapped_column(String(160))
    first_independent: Mapped[bool] = mapped_column(Boolean)
    second_independent: Mapped[bool] = mapped_column(Boolean)
    completed_at: Mapped[int] = mapped_column(BigInteger)
    platform: Mapped[str] = mapped_column(String(32))
