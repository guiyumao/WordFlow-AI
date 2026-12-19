import json
import re
import uuid
from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.api.deps import get_current_user
from app.core.exceptions import AppBusinessError
from app.database.session import get_db
from app.models.all_models import AIConversationMessageModel, AIConversationModel, UserModel
from app.schemas.ai_extended_schemas import (
    DialogueMessageRequest,
    DialogueStartRequest,
    OcrAnalyzeRequest,
    ReadingGenerateRequest,
    SpeakingAnalyzeRequest,
    WritingCorrectRequest,
)
from app.services.ai.cache import record_token_usage
from app.services.ai.prompt_manager import PromptManager
from app.services.ai.provider import get_llm_provider

router = APIRouter(prefix="/ai", tags=["AI Extended Modules"])


@router.post("/conversations")
def start_conversation(req: DialogueStartRequest, user: UserModel = Depends(get_current_user),
                       db: Session = Depends(get_db)):
    conv_id = str(uuid.uuid4())
    conv = AIConversationModel(
        id=conv_id,
        user_id=user.id,
        scenario=req.scenario,
        role_name=req.role_name,
        cefr_level=req.cefr_level,
        target_words_json=json.dumps(req.target_words, ensure_ascii=False),
    )
    opening = (
        f"Hello! I'm your {req.role_name} for today's '{req.scenario}' practice ({req.cefr_level}). "
        + (f"Try using these words: {', '.join(req.target_words)}. " if req.target_words else "")
        + "How would you like to start?"
    )
    msg = AIConversationMessageModel(
        id=str(uuid.uuid4()),
        conversation_id=conv_id,
        sender="AI",
        content=opening,
    )
    db.add(conv)
    db.add(msg)
    db.commit()
    return {
        "code": 0,
        "message": "ok",
        "data": {
            "conversation_id": conv_id,
            "opening_message": opening,
            "is_preview": get_llm_provider() is None,
        },
    }


@router.post("/conversations/{conv_id}/messages")
async def send_dialogue_message(conv_id: str, req: DialogueMessageRequest,
                                user: UserModel = Depends(get_current_user),
                                db: Session = Depends(get_db)):
    conv = db.get(AIConversationModel, conv_id)
    if not conv or conv.user_id != user.id:
        raise AppBusinessError(40406, "Conversation not found", status_code=404)

    target_words = json.loads(conv.target_words_json or "[]")
    user_msg = AIConversationMessageModel(
        id=str(uuid.uuid4()),
        conversation_id=conv_id,
        sender="USER",
        content=req.content,
    )
    provider = get_llm_provider()
    if provider is not None:
        history = "\n".join(f"{m.sender}: {m.content}" for m in conv.messages[-6:])
        sys_p, usr_p = PromptManager.render(
            "dialogue",
            role_name=conv.role_name,
            scenario=conv.scenario,
            cefr_level=conv.cefr_level,
            target_words=", ".join(target_words),
            history=history,
            user_message=req.content,
        )
        llm_res = await provider.generate_json(sys_p, usr_p)
        data = llm_res.data
        record_token_usage(db, "dialogue", llm_res.prompt_tokens, llm_res.completion_tokens, False)
    else:
        used = [w for w in target_words if contains_word(req.content, w)]
        data = {
            "reply": f"That's a clear point! Could you elaborate a bit more on '{req.content[:40]}'?",
            "has_error": False,
            "correction": "",
            "better_expression": f"In a more formal {conv.scenario} setting, you might also say: 'I'd like to address that point directly.'",
            "used_target_words": used,
        }
        record_token_usage(db, "dialogue", 0, 0, True)

    if not isinstance(data.get("reply"), str) or not data["reply"].strip():
        raise AppBusinessError(50203, "AI 对话响应缺少文本，请重试。", 502)
    recognized = data.get("used_target_words")
    if not isinstance(recognized, list):
        recognized = []
    accepted = {word.casefold() for word in recognized if isinstance(word, str)}
    data["used_target_words"] = [
        word for word in target_words if word.casefold() in accepted and contains_word(req.content, word)
    ]
    data["is_preview"] = provider is None
    ai_msg = AIConversationMessageModel(
        id=str(uuid.uuid4()),
        conversation_id=conv_id,
        sender="AI",
        content=data.get("reply", ""),
        correction_json=json.dumps({"has_error": data.get("has_error", False),
                                    "correction": data.get("correction", ""),
                                    "used_target_words": data["used_target_words"],
                                    "is_preview": data["is_preview"]}, ensure_ascii=False),
        better_expression=data.get("better_expression", ""),
    )
    db.add_all([user_msg, ai_msg])
    db.commit()
    return {"code": 0, "message": "ok", "data": data}


def contains_word(text: str, word: str) -> bool:
    return re.search(r"(?<!\w)" + re.escape(word) + r"(?!\w)", text, flags=re.IGNORECASE) is not None


@router.get("/conversations/{conv_id}")
def read_conversation(conv_id: str, user: UserModel = Depends(get_current_user),
                      db: Session = Depends(get_db)):
    conversation = db.get(AIConversationModel, conv_id)
    if conversation is None or conversation.user_id != user.id:
        raise AppBusinessError(40406, "对话记录不存在。", 404)
    target = json.loads(conversation.target_words_json)
    used = set()
    messages = []
    for message in conversation.messages:
        details = json.loads(message.correction_json or "{}")
        used.update(details.get("used_target_words", []))
        messages.append({
            "sender": message.sender,
            "content": message.content,
            "correction": details.get("correction", ""),
            "used_target_words": details.get("used_target_words", []),
            "is_preview": details.get("is_preview", False),
            "better_expression": message.better_expression or "",
        })
    return {"code": 0, "message": "ok", "data": {
        "conversation_id": conv_id, "target_words": target, "messages": messages,
        "used_target_words": [word for word in target if word in used],
        "scenario": conversation.scenario, "role": conversation.role_name, "cefr_level": conversation.cefr_level,
    }}


@router.post("/speaking/analyze")
async def analyze_speaking(req: SpeakingAnalyzeRequest, user: UserModel = Depends(get_current_user),
                           db: Session = Depends(get_db)):
    provider = get_llm_provider()
    if provider is not None:
        sys_p, usr_p = PromptManager.render(
            "speaking_eval",
            mode=req.mode,
            reference_text=req.reference_text,
            transcript=req.transcript,
        )
        llm_res = await provider.generate_json(sys_p, usr_p)
        data = llm_res.data
        record_token_usage(db, "speaking", llm_res.prompt_tokens, llm_res.completion_tokens, False)
    else:
        data = {
            "grammar_issues": [],
            "vocab_issues": [],
            "naturalness": "示例预览。配置模型后可获取表达反馈。",
            "optimized_text": req.transcript,
        }
        record_token_usage(db, "speaking", 0, 0, True)
    data = {field: data.get(field) for field in ("grammar_issues", "vocab_issues", "naturalness", "optimized_text")}
    data["pronunciation_note"] = "当前报告基于转写文本。音素级发音评估需接入专业语音服务。"
    data["is_preview"] = provider is None
    return {"code": 0, "message": "ok", "data": data}


@router.post("/writing/correct")
async def correct_writing(req: WritingCorrectRequest, user: UserModel = Depends(get_current_user),
                          db: Session = Depends(get_db)):
    provider = get_llm_provider()
    if provider is not None:
        sys_p, usr_p = PromptManager.render(
            "writing_correct",
            exam_type=req.exam_type,
            prompt_title=req.prompt_title,
            text=req.text,
        )
        llm_res = await provider.generate_json(sys_p, usr_p)
        data = llm_res.data
        record_token_usage(db, "writing", llm_res.prompt_tokens, llm_res.completion_tokens, False)
    else:
        data = {
            "corrected_text": req.text,
            "objective_errors": [],
            "style_suggestions": [
                {
                    "original": req.text[:60],
                    "suggestion": "建议使用过渡连接词（Furthermore / Consequently）增强段落逻辑衔接。",
                    "reason_zh": "表达风格优化建议（非语法错误）",
                }
            ],
            "summary_zh": "示例预览。配置 AI 模型后可获取逐句批改。",
            "est_score_note": "配置 AI 模型后可获取练习参考估分。",
        }
        record_token_usage(db, "writing", 0, 0, True)
    data["is_preview"] = provider is None
    return {"code": 0, "message": "ok", "data": data}


@router.post("/reading/generate")
async def generate_reading(req: ReadingGenerateRequest, user: UserModel = Depends(get_current_user),
                           db: Session = Depends(get_db)):
    provider = get_llm_provider()
    if provider is not None:
        sys_p, usr_p = PromptManager.render(
            "reading_gen",
            exam_type=req.exam_type,
            cefr_level=req.cefr_level,
            include_words=", ".join(req.include_words),
        )
        llm_res = await provider.generate_json(sys_p, usr_p)
        data = llm_res.data
        record_token_usage(db, "reading", llm_res.prompt_tokens, llm_res.completion_tokens, False)
    else:
        w = ", ".join(req.include_words) if req.include_words else "resilient, paradigm"
        data = {
            "title": f"{req.exam_type} Reading ({req.cefr_level})",
            "content_en": f"Modern research emphasizes a {w.split(',')[0].strip()} approach to complex problems. Although initial obstacles often appear ambiguous, systematic analysis makes steady progress feasible.",
            "sentences": [
                {
                    "en": f"Modern research emphasizes a {w.split(',')[0].strip()} approach to complex problems.",
                    "zh": "现代研究强调以有韧性的方法应对复杂问题。",
                    "is_long_sentence": False,
                    "syntax_analysis_zh": "主谓宾结构，to complex problems 作后置定语修饰 approach。",
                },
                {
                    "en": "Although initial obstacles often appear ambiguous, systematic analysis makes steady progress feasible.",
                    "zh": "尽管最初的障碍往往显得模棱两可，但系统性的分析使稳步推进成为可能。",
                    "is_long_sentence": True,
                    "syntax_analysis_zh": "Although 引导让步状语从句；主句含 make + 宾语 + 宾补 (feasible) 结构。",
                },
            ],
            "quiz": [
                {
                    "question": "What makes steady progress feasible according to the passage?",
                    "options": ["A. Ambiguous obstacles", "B. Systematic analysis", "C. Ignoring problems", "D. Random guessing"],
                    "answer_index": 1,
                    "explanation_zh": "原文明确提到 systematic analysis makes steady progress feasible。",
                }
            ],
        }
        record_token_usage(db, "reading", 0, 0, True)
    data["is_preview"] = provider is None
    return {"code": 0, "message": "ok", "data": data}


@router.post("/ocr/analyze")
async def analyze_ocr_words(req: OcrAnalyzeRequest, user: UserModel = Depends(get_current_user),
                            db: Session = Depends(get_db)):
    provider = get_llm_provider()
    if provider is not None:
        sys_p, usr_p = PromptManager.render(
            "context_analyze",
            context_text=req.context_text,
            target_words=", ".join(req.unknown_words),
        )
        llm_res = await provider.generate_json(sys_p, usr_p)
        data = llm_res.data
        record_token_usage(db, "ocr_analyze", llm_res.prompt_tokens, llm_res.completion_tokens, False)
    else:
        data = {
            "analyses": [
                {
                    "word": w,
                    "pos": "context",
                    "context_meaning_zh": f"拍照识别原文中“{w}”的语境释义（建议结合前后句搭配记忆）",
                    "grammar_role": "关键实词",
                    "common_mistake_zh": "注意一词多义在试卷原文中的具体指向。",
                }
                for w in req.unknown_words
            ]
        }
        record_token_usage(db, "ocr_analyze", 0, 0, True)
    data["is_preview"] = provider is None
    return {"code": 0, "message": "ok", "data": data}
