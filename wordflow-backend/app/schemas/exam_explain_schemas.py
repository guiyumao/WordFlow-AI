from pydantic import BaseModel, Field


class ExamExplainRequest(BaseModel):
    question_id: str
    question_stem: str
    options: list[str] = Field(default_factory=list)
    passage: str = ""
    official_answer: str = ""
    answer_status: str = "UNVERIFIED"
    follow_up: str = ""
