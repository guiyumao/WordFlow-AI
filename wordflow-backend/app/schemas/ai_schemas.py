from pydantic import BaseModel, Field, model_validator


class StoryGenerateRequest(BaseModel):
    target_words: list[str] = Field(..., min_length=1, max_length=20)
    exam_system: str = "KAOYAN_1"
    cefr_level: str = "B2"
    theme: str = "Academic & Personal Growth"


class ContextAnalyzeRequest(BaseModel):
    context_text: str = Field(..., min_length=5, max_length=4000)
    target_words: list[str] = Field(..., min_length=1, max_length=20)


class StorySentence(BaseModel):
    en: str = Field(min_length=1)
    zh: str = Field(min_length=1)
    grammar_note: str = ""


class StoryQuizItem(BaseModel):
    question: str = Field(min_length=1)
    options: list[str] = Field(min_length=2, max_length=8)
    answer_index: int = Field(ge=0)
    explanation_zh: str = ""

    @model_validator(mode="after")
    def validate_answer_index(self):
        if self.answer_index >= len(self.options):
            raise ValueError("answer_index must point to an available option")
        return self


class StoryExpression(BaseModel):
    phrase: str
    meaning_zh: str


class StoryContent(BaseModel):
    title: str = Field(min_length=1)
    content_en: str = Field(min_length=1)
    sentences: list[StorySentence] = Field(min_length=1)
    quiz: list[StoryQuizItem] = Field(min_length=1)
    key_expressions: list[StoryExpression] = Field(default_factory=list)
