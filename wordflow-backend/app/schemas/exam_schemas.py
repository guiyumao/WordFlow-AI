from typing import Any
from pydantic import BaseModel, Field


class ExamAttemptCreateRequest(BaseModel):
    paper_id: str | None = None
    mode: str = "FULL_EXAM"
    question_ids: list[str] = Field(default_factory=list)


class AnswerItem(BaseModel):
    question_id: str
    user_answer: str
    time_spent_sec: int = 0


class ExamAttemptSaveAnswersRequest(BaseModel):
    answers: list[AnswerItem]


class ExamAttemptSubmitRequest(BaseModel):
    elapsed_sec: int = 0
    answers: list[AnswerItem] = Field(default_factory=list)


class WrongQuestionReviewRequest(BaseModel):
    question_id: str
    is_correct: bool
    user_answer: str = ""
