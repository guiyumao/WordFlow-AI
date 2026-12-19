from pydantic import BaseModel, Field


class EvidenceIn(BaseModel):
    word_id: int
    word_text: str = ""
    dimension: str
    outcome: bool
    hint_used: bool = False
    answered_text: str = ""
    detail: dict = Field(default_factory=dict)
    # One id per real answer; a retry after a failed upload reuses it.
    attempt_id: str = ""
    # Device clock, milliseconds. Offline uploads keep the real study date.
    answered_at: int = 0


class ChallengeStartIn(BaseModel):
    scenario: str = ""
    cefr_level: str = "B1"
    target_words: list[str] = Field(default_factory=list)


class ChallengeTurnIn(BaseModel):
    content: str = Field(..., min_length=1, max_length=2000)
