from pydantic import BaseModel, Field


class DialogueStartRequest(BaseModel):
    scenario: str = "Daily Chat"
    role_name: str = "Friendly Tutor"
    cefr_level: str = "B1"
    target_words: list[str] = Field(default_factory=list)


class DialogueMessageRequest(BaseModel):
    content: str = Field(..., min_length=1, max_length=2000)
    is_voice: bool = False


class SpeakingCoachTurnRequest(BaseModel):
    request_id: str = Field(..., min_length=6, max_length=64)
    content: str = Field(..., min_length=1, max_length=2000)
    is_voice: bool = False
    skip_feedback: bool = False


class SpeakingAnalyzeRequest(BaseModel):
    mode: str = "FREE_SPEAKING"
    reference_text: str = ""
    transcript: str = Field(..., min_length=1, max_length=3000)


class WritingCorrectRequest(BaseModel):
    prompt_title: str = "Free Writing"
    text: str = Field(..., min_length=5, max_length=10000)
    exam_type: str = "KAOYAN_1"


class ReadingGenerateRequest(BaseModel):
    cefr_level: str = "B2"
    exam_type: str = "KAOYAN_1"
    include_words: list[str] = Field(default_factory=list)


class OcrAnalyzeRequest(BaseModel):
    context_text: str = Field(..., min_length=3, max_length=5000)
    unknown_words: list[str] = Field(..., min_length=1, max_length=30)
