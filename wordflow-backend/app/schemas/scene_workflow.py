"""Original bilingual text supplied by staff; no arbitrary HTML, image or credit uploads."""
import re
from typing import Annotated, Literal
from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator

Short = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=160)]
Line = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=800)]
Revision = Annotated[int, Field(strict=True, ge=1)]
Status = Literal["draft", "submitted", "approved", "rejected", "published", "offline"]


class StrictBody(BaseModel):
    model_config = ConfigDict(extra="forbid")


class SceneContent(StrictBody):
    target: Short
    phrase: Short
    meaning: Line
    scene: Line
    first: Line
    firstZh: Line
    second: Line
    secondZh: Line
    tip: Line

    @model_validator(mode="after")
    def check_cloze(self):
        self.target = " ".join(self.target.lower().replace("’", "'").split())
        self.phrase = " ".join(self.phrase.lower().replace("’", "'").split())
        if not re.fullmatch(r"[a-z]+(?:[' -][a-z]+)*", self.target):
            raise ValueError("请输入英文词头或搭配")
        if " " not in self.phrase or (" " in self.target and self.target != self.phrase):
            raise ValueError("搭配须包含多个词；多词词头须与搭配一致")
        def once(haystack, needle):
            pattern = r"(?<![a-z'-])" + re.escape(needle) + r"(?![a-z'-])"
            return len(re.findall(pattern, haystack.replace("’", "'"), re.I | re.ASCII)) == 1
        if not once(self.phrase, self.target) or not all(
            once(line, self.phrase) and once(line, self.target) for line in (self.first, self.second)
        ):
            raise ValueError("两条例句都须恰好一次包含词头与完整搭配")
        if self.first.casefold() == self.second.casefold() or self.firstZh == self.secondZh:
            raise ValueError("请提供两条不同的例句及其译文")
        return self


class Create(StrictBody):
    content: SceneContent


class Edit(Create):
    revision: Revision


class Transition(StrictBody):
    revision: Revision
    reason: Annotated[str, StringConstraints(strip_whitespace=True, max_length=500)] = ""
    version: Revision | None = None
