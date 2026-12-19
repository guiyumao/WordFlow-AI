from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.api.deps import get_current_user
from app.core.config import settings
from app.database.session import get_db
from app.models.all_models import UserModel
from app.schemas.exam_explain_schemas import ExamExplainRequest
from app.services.ai.cache import get_cached_response, make_cache_key, record_token_usage, save_cached_response
from app.services.ai.prompt_manager import PromptManager
from app.services.ai.provider import get_llm_provider

router = APIRouter(prefix="/ai/exam", tags=["AI Exam Explanation"])


@router.post("/explain")
async def explain_exam_question(req: ExamExplainRequest, user: UserModel = Depends(get_current_user),
                                db: Session = Depends(get_db)):
    provider = get_llm_provider()
    source = {"url": settings.llm_base_url, "model": settings.llm_model} if provider else "preview"
    cache_key = make_cache_key("exam_explain", {"user": user.id, "request": req.model_dump(), "source": source})
    answer = req.official_answer.strip()
    verified = req.answer_status == "OFFICIAL_VERIFIED" and bool(answer)
    practice = req.answer_status == "PRACTICE_KEY" and bool(answer)
    disclaimer = (
        "依据所提供的官方答案，以下为 AI 参考解析。" if verified else
        "训练参考答案，以下为 AI 参考解析。" if practice else
        "当前题目缺少官方核实标准答案，以下为 AI 推理参考。"
    )
    cached = get_cached_response(db, cache_key)
    if cached:
        return {"code": 0, "message": "ok", "data": cached}

    if provider is not None:
        sys_p, usr_p = PromptManager.render(
            "exam_explain",
            question_stem=req.question_stem,
            options=", ".join(req.options),
            passage=req.passage[:3500],
            official_answer=answer if verified or practice else "",
            answer_status=req.answer_status if verified or practice else "UNVERIFIED",
            follow_up=req.follow_up,
        )
        llm_res = await provider.generate_json(sys_p, usr_p)
        data = llm_res.data
        record_token_usage(db, "exam_explain", llm_res.prompt_tokens, llm_res.completion_tokens, False)
    else:
        data = {
            "correct_answer": "待核实",
            "option_analyses": [
                f"选项分析：{opt} —— 需对照原文关键词与逻辑转折词逐一排除。" for opt in req.options
            ],
            "passage_location": "请重点定位原文中的因果、转折（however / yet / rather）及指代句。",
            "key_vocab": ["address", "compromise", "subtle"],
            "grammar_points": ["长难句中注意定语从句与插入语的剥离。"],
            "solving_tips_zh": req.follow_up if req.follow_up else "先看题干定位词，再回原文比对同义替换。",
        }
        record_token_usage(db, "exam_explain", 0, 0, True)

    data["is_preview"] = provider is None
    data["disclaimer_zh"] = disclaimer if provider else "示例预览。 " + disclaimer
    if verified or practice:
        data["correct_answer"] = answer
    save_cached_response(db, cache_key, "exam_explain", data)
    return {"code": 0, "message": "ok", "data": data}
