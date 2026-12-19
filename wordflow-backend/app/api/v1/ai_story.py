import json

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.api.deps import get_current_user
from app.core.exceptions import AppBusinessError
from app.database.session import get_db
from app.models.all_models import AIStoryModel, UserModel
from app.schemas.ai_schemas import ContextAnalyzeRequest, StoryGenerateRequest
from app.services.ai.memory import MemoryRequest, generate_memory
from app.services.ai.story_service import analyze_context, generate_story

router = APIRouter(prefix="/ai", tags=["AI Context & Story"])


@router.post("/memory")
async def memory(req: MemoryRequest, user: UserModel = Depends(get_current_user),
                 db: Session = Depends(get_db)):
    return {"code": 0, "message": "ok", "data": await generate_memory(db, req, user.id)}


@router.post("/stories")
async def create_story(req: StoryGenerateRequest, user: UserModel = Depends(get_current_user),
                       db: Session = Depends(get_db)):
    data = await generate_story(db, req, user.id)
    return {"code": 0, "message": "ok", "data": data}


@router.get("/stories/{story_id}")
def get_story(story_id: str, user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    row = db.get(AIStoryModel, story_id)
    if not row or row.user_id != user.id:
        raise AppBusinessError(40402, "Story not found", status_code=404)
    return {
        "code": 0,
        "message": "ok",
        "data": {
            "story_id": row.id,
            "exam_system": row.pack_id,
            "theme": row.theme,
            "cefr_level": row.cefr_level,
            "target_words": json.loads(row.target_words_json),
            "content_en": row.content_en,
            "sentences": json.loads(row.sentences_json),
            "quiz": json.loads(row.quiz_json),
        },
    }


@router.post("/context")
async def analyze_word_context(req: ContextAnalyzeRequest, user: UserModel = Depends(get_current_user),
                               db: Session = Depends(get_db)):
    data = await analyze_context(db, req, user.id)
    return {"code": 0, "message": "ok", "data": data}
