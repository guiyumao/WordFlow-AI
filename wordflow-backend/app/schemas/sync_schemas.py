from pydantic import BaseModel, Field, field_validator
import re


class ProgressSyncItem(BaseModel):
    id: str = Field(max_length=64)
    word_id: int
    word_text: str = Field(default="", max_length=128)
    pack_id: str = Field(max_length=32)
    is_in_wordbook: bool = False
    is_favorite: bool = False
    mastery_level: int = 0
    fsrs_state: int = 0
    difficulty: float = 5.0
    stability: float = 0.0
    reps: int = 0
    lapses: int = 0
    last_review_at: int = 0
    due_at: int = 0
    updated_at: int = 0


class ReviewLogSyncItem(BaseModel):
    id: str = Field(max_length=64)
    progress_id: str = Field(max_length=64)
    rating: int
    state_before: int
    stability_before: float
    difficulty_before: float
    elapsed_days: float
    scheduled_days: float
    review_duration_ms: int
    reviewed_at: int
    voided_at: int = Field(default=0, ge=0)


class ExamAttemptSyncItem(BaseModel):
    id: str = Field(max_length=64)
    mode: str = Field(max_length=32)
    paper_id: str = Field(max_length=64)
    objective_score: float = Field(ge=0)
    subjective_est_score: float = Field(default=0.0, ge=0)
    elapsed_sec: int = Field(ge=0)
    answers_json: str = Field(max_length=400000)
    submitted_at: int = Field(gt=0)


class WrongQuestionSyncItem(BaseModel):
    question_id: str = Field(max_length=64)
    system_id: str = Field(max_length=32)
    paper_year: int
    question_type: str = Field(max_length=32)
    wrong_count: int = Field(ge=0)
    last_user_answer: str = Field(max_length=40000)
    ai_diagnosis: str = Field(max_length=40000)
    is_resolved: bool
    updated_at: int = Field(ge=0)


class CheckinSyncItem(BaseModel):
    checkin_date: str = Field(min_length=10, max_length=10)
    created_at: int = Field(default=0, ge=0)

    @field_validator("checkin_date")
    @classmethod
    def _date_shape(cls, value: str) -> str:
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", value):
            raise ValueError("checkin_date 必须是 YYYY-MM-DD")
        return value


class SyncBatchRequest(BaseModel):
    progress_items: list[ProgressSyncItem] = Field(default_factory=list, max_length=100)
    review_logs: list[ReviewLogSyncItem] = Field(default_factory=list, max_length=200)
    exam_attempts: list[ExamAttemptSyncItem] = Field(default_factory=list, max_length=40)
    wrong_questions: list[WrongQuestionSyncItem] = Field(default_factory=list, max_length=60)
    checkins: list[CheckinSyncItem] = Field(default_factory=list, max_length=30)


class SyncPushRequest(SyncBatchRequest):
    """push 请求在批量结构上增加幂等 operation_id。"""

    operation_id: str | None = Field(default=None, max_length=64)
