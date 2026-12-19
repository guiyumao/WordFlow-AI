import json
import math
from threading import Lock
import re
import uuid
from fastapi import APIRouter, Depends, Query
from sqlalchemy.exc import IntegrityError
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
    SpeakingCoachTurnRequest,
    WritingCorrectRequest,
)
from app.services.ai.cache import record_token_usage
from app.services.ai.prompt_manager import PromptManager
from app.services.ai.provider import get_llm_provider

router = APIRouter(prefix="/ai", tags=["AI Extended Modules"])
# Avoid repeated model calls and stale contexts for overlapping requests in this worker.
# Deterministic message primary keys also prevent duplicate rows across workers.
_turn_guard = Lock()
_active_conversations: set[str] = set()

PRONUNCIATION_NOTE = (
    "分数仅为口语表达练习参考（非四六级/雅思成绩），仅基于转写文本评价，不包含发音、重音或语速评估。"
)

SCENARIO_OPENINGS = {
    "coffee shop": (
        "Hi there! Welcome to Morning Brew. What can I get started for you today?",
        "你好，欢迎来到 Morning Brew。今天想点些什么？",
    ),
    "点咖啡": (
        "Hi there! Welcome to Morning Brew. What can I get started for you today?",
        "你好，欢迎来到 Morning Brew。今天想点些什么？",
    ),
    "asking for directions": (
        "Excuse me? Oh, sure—I live nearby. Where are you trying to get to?",
        "嗯？当然可以，我就住这附近。你想去哪里？",
    ),
    "问路": (
        "Excuse me? Oh, sure—I live nearby. Where are you trying to get to?",
        "嗯？当然可以，我就住这附近。你想去哪里？",
    ),
    "job interview": (
        "Thanks for coming in today. Could you start by telling me a little about yourself?",
        "感谢你今天来面试。可以先简单介绍一下自己吗？",
    ),
    "面试": (
        "Thanks for coming in today. Could you start by telling me a little about yourself?",
        "感谢你今天来面试。可以先简单介绍一下自己吗？",
    ),
}


def _safe_json_dict(raw: str | None) -> dict:
    try:
        parsed = json.loads(raw or "{}")
        return parsed if isinstance(parsed, dict) else {}
    except (ValueError, TypeError):
        return {}


def _build_opening(req: DialogueStartRequest) -> tuple[str, str]:
    preset = SCENARIO_OPENINGS.get(req.scenario.strip().casefold())
    if preset:
        return preset
    opening = (
        f"Hello! I'm your {req.role_name} for today's '{req.scenario}' practice ({req.cefr_level}). "
        + (f"Try using these words: {', '.join(req.target_words)}. " if req.target_words else "")
        + "How would you like to start?"
    )
    opening_zh = f"你好！我是你今天「{req.scenario}」练习（{req.cefr_level}）的 {req.role_name}。你想怎么开始？"
    return opening, opening_zh


def _validate_int_score(raw: object, field_name: str, max_value: int) -> int:
    if isinstance(raw, bool) or not isinstance(raw, (int, float)):
        raise AppBusinessError(50203, f"AI 评分字段 {field_name} 无效，请重试。", 502)
    if not 0 <= raw <= max_value or not math.isfinite(raw):
        raise AppBusinessError(50203, f"AI 评分字段 {field_name} 超出范围，请重试。", 502)
    return int(round(raw))


def _bounded_str(raw: object, max_len: int) -> str:
    if raw is None:
        return ""
    if not isinstance(raw, str):
        return ""
    return raw.strip()[:max_len]


def _validate_speaking_turn_payload(data: dict, target_words: list[str], user_text: str) -> dict:
    reply = _bounded_str(data.get("reply"), 800)
    if not reply:
        raise AppBusinessError(50203, "AI 接话响应缺少文本，请重试。", 502)

    relevance = _validate_int_score(data.get("relevance"), "relevance", 35)
    grammar = _validate_int_score(data.get("grammar"), "grammar", 25)
    vocabulary = _validate_int_score(data.get("vocabulary"), "vocabulary", 25)
    clarity = _validate_int_score(data.get("clarity"), "clarity", 15)
    total = relevance + grammar + vocabulary + clarity

    raw_issues = data.get("issues_zh")
    if raw_issues is None:
        issues_zh = []
    elif isinstance(raw_issues, list):
        issues_zh = [_bounded_str(item, 240) for item in raw_issues if isinstance(item, str) and item.strip()][:2]
    else:
        raise AppBusinessError(50203, "AI 反馈字段 issues_zh 无效，请重试。", 502)

    recognized = data.get("used_target_words")
    accepted = (
        {word.casefold() for word in recognized if isinstance(word, str)}
        if isinstance(recognized, list)
        else set()
    )
    used_target_words = [
        word for word in target_words if word.casefold() in accepted and contains_word(user_text, word)
    ]

    return {
        "score": {
            "total": total,
            "relevance": relevance,
            "grammar": grammar,
            "vocabulary": vocabulary,
            "clarity": clarity,
        },
        "highlighted_fragment": _bounded_str(data.get("highlighted_fragment"), 240),
        "issues_zh": issues_zh,
        "natural_rewrite": _bounded_str(data.get("natural_rewrite"), 400),
        "summary_zh": _bounded_str(data.get("summary_zh"), 240),
        "reply": reply,
        "reply_zh": _bounded_str(data.get("reply_zh"), 400),
        "used_target_words": used_target_words,
        "pronunciation_note": PRONUNCIATION_NOTE,
        "feedback_skipped": False,
        "is_preview": False,
    }


def _find_turn_by_request_id(conv: AIConversationModel, request_id: str, content: str) -> dict | None:
    for message in conv.messages:
        if message.sender == "USER":
            details = _safe_json_dict(message.correction_json)
            if details.get("kind") == "speaking_coach" and details.get("request_id") == request_id:
                if message.content != content.strip():
                    raise AppBusinessError(40934, "此请求编号已用于另一句，请重新提交。", 409)
                break
    for message in conv.messages:
        if message.sender != "AI":
            continue
        details = _safe_json_dict(message.correction_json)
        if details.get("request_id") == request_id and details.get("kind") == "speaking_coach":
            return {
                "request_id": request_id,
                "conversation_id": conv.id,
                "score": details.get("score"),
                "highlighted_fragment": details.get("highlighted_fragment", ""),
                "issues_zh": details.get("issues_zh", []),
                "natural_rewrite": details.get("natural_rewrite", message.better_expression or ""),
                "summary_zh": details.get("summary_zh", ""),
                "reply": message.content,
                "reply_zh": details.get("reply_zh", ""),
                "used_target_words": details.get("used_target_words", []),
                "pronunciation_note": details.get("pronunciation_note", PRONUNCIATION_NOTE),
                "feedback_skipped": bool(details.get("feedback_skipped", False)),
                "is_preview": bool(details.get("is_preview", False)),
                "deduplicated": True,
            }
    return None


@router.get("/conversations")
def list_conversations(limit: int = Query(default=20, ge=1, le=50),
                       user: UserModel = Depends(get_current_user),
                       db: Session = Depends(get_db)):
    rows = (
        db.query(AIConversationModel)
        .filter(AIConversationModel.user_id == user.id)
        .order_by(AIConversationModel.created_at.desc())
        .limit(limit)
        .all()
    )
    items = []
    for conv in rows:
        user_turns = sum(1 for m in conv.messages if m.sender == "USER")
        last_text = conv.messages[-1].content[:100] if conv.messages else ""
        items.append({
            "conversation_id": conv.id,
            "scenario": conv.scenario,
            "role": conv.role_name,
            "cefr_level": conv.cefr_level,
            "turn_count": user_turns,
            "preview_text": last_text,
            "created_at": conv.created_at.isoformat() if conv.created_at else "",
        })
    return {"code": 0, "message": "ok", "data": {"items": items}}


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
    opening, opening_zh = _build_opening(req)
    msg = AIConversationMessageModel(
        id=str(uuid.uuid4()),
        conversation_id=conv_id,
        sender="AI",
        content=opening,
        correction_json=json.dumps({"reply_zh": opening_zh, "is_opening": True}, ensure_ascii=False),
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
            "opening_zh": opening_zh,
            "is_preview": get_llm_provider() is None,
        },
    }


@router.post("/conversations/{conv_id}/speaking-turn")
async def send_speaking_coach_turn(conv_id: str, req: SpeakingCoachTurnRequest,
                                   user: UserModel = Depends(get_current_user),
                                   db: Session = Depends(get_db)):
    conv = db.get(AIConversationModel, conv_id)
    if not conv or conv.user_id != user.id:
        raise AppBusinessError(40406, "对话记录不存在。", status_code=404)

    if not req.content.strip():
        raise AppBusinessError(42234, "内容不能为空。", 422)
    existing = _find_turn_by_request_id(conv, req.request_id, req.content)
    if existing is not None:
        return {"code": 0, "message": "ok", "data": existing}
    with _turn_guard:
        if conv_id in _active_conversations:
            raise AppBusinessError(40935, "该会话有一轮正在评分，请稍后重试。", 409)
        _active_conversations.add(conv_id)
    try:
        return await _complete_speaking_coach_turn(conv, req, db)
    finally:
        with _turn_guard:
            _active_conversations.discard(conv_id)


async def _complete_speaking_coach_turn(conv: AIConversationModel, req: SpeakingCoachTurnRequest, db: Session):
    conv_id = conv.id
    provider = get_llm_provider()
    if provider is None:
        raise AppBusinessError(
            50301,
            "服务端未配置 AI 模型密钥，这轮暂未评分。请先配置 LLM_API_KEY。",
            status_code=503,
        )

    target_words = json.loads(conv.target_words_json or "[]")
    history = "\n".join(f"{m.sender}: {m.content}" for m in conv.messages[-8:])

    if req.skip_feedback:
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
        reply = _bounded_str(llm_res.data.get("reply"), 800)
        if not reply:
            raise AppBusinessError(50203, "AI 接话响应缺少文本，请重试。", 502)
        record_token_usage(db, "speaking_coach_skip", llm_res.prompt_tokens, llm_res.completion_tokens, False)
        turn_data = {
            "score": None,
            "highlighted_fragment": "",
            "issues_zh": [],
            "natural_rewrite": "",
            "summary_zh": "已跳过本轮评分，继续对话。",
            "reply": reply,
            "reply_zh": _bounded_str(llm_res.data.get("reply_zh"), 400),
            "used_target_words": [],
            "pronunciation_note": PRONUNCIATION_NOTE,
            "feedback_skipped": True,
            "is_preview": False,
        }
    else:
        sys_p, usr_p = PromptManager.render(
            "speaking_coach_turn",
            role_name=conv.role_name,
            scenario=conv.scenario,
            cefr_level=conv.cefr_level,
            target_words=", ".join(target_words) if target_words else "(none)",
            history=history,
            user_message=req.content,
        )
        llm_res = await provider.generate_json(sys_p, usr_p)
        record_token_usage(db, "speaking_coach", llm_res.prompt_tokens, llm_res.completion_tokens, False)
        turn_data = _validate_speaking_turn_payload(llm_res.data, target_words, req.content)

    # Re-check right before insert in case a duplicate request raced while awaiting the LLM.
    db.expire(conv, ["messages"])
    raced = _find_turn_by_request_id(conv, req.request_id, req.content)
    if raced is not None:
        return {"code": 0, "message": "ok", "data": raced}

    user_msg = AIConversationMessageModel(
        id=str(uuid.uuid5(uuid.NAMESPACE_URL, f"wordflow/speaking/{conv_id}/{req.request_id}/user")),
        conversation_id=conv_id,
        sender="USER",
        content=req.content.strip(),
        correction_json=json.dumps({
            "kind": "speaking_coach",
            "request_id": req.request_id,
            "is_voice": req.is_voice,
        }, ensure_ascii=False),
    )
    ai_msg = AIConversationMessageModel(
        id=str(uuid.uuid5(uuid.NAMESPACE_URL, f"wordflow/speaking/{conv_id}/{req.request_id}/ai")),
        conversation_id=conv_id,
        sender="AI",
        content=turn_data["reply"],
        correction_json=json.dumps({
            "kind": "speaking_coach",
            "request_id": req.request_id,
            "score": turn_data["score"],
            "highlighted_fragment": turn_data["highlighted_fragment"],
            "issues_zh": turn_data["issues_zh"],
            "natural_rewrite": turn_data["natural_rewrite"],
            "summary_zh": turn_data["summary_zh"],
            "reply_zh": turn_data["reply_zh"],
            "used_target_words": turn_data["used_target_words"],
            "pronunciation_note": turn_data["pronunciation_note"],
            "feedback_skipped": turn_data["feedback_skipped"],
            "is_preview": False,
        }, ensure_ascii=False),
        better_expression=turn_data["natural_rewrite"],
    )
    db.add_all([user_msg, ai_msg])
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        winner = db.get(AIConversationModel, conv_id)
        if winner is None:
            raise
        replay = _find_turn_by_request_id(winner, req.request_id, req.content)
        if replay is None:
            raise
        return {"code": 0, "message": "ok", "data": replay}

    return {
        "code": 0,
        "message": "ok",
        "data": {
            "request_id": req.request_id,
            "conversation_id": conv_id,
            **turn_data,
            "deduplicated": False,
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
    target = json.loads(conversation.target_words_json or "[]")
    used = set()
    messages = []
    for message in conversation.messages:
        details = _safe_json_dict(message.correction_json)
        used.update(details.get("used_target_words", []))
        messages.append({
            "sender": message.sender,
            "content": message.content,
            "correction": details.get("correction", ""),
            "used_target_words": details.get("used_target_words", []),
            "is_preview": details.get("is_preview", False),
            "better_expression": message.better_expression or "",
            "kind": details.get("kind", ""),
            "request_id": details.get("request_id", ""),
            "score": details.get("score"),
            "highlighted_fragment": details.get("highlighted_fragment", ""),
            "issues_zh": details.get("issues_zh", []),
            "natural_rewrite": details.get("natural_rewrite", message.better_expression or ""),
            "summary_zh": details.get("summary_zh", ""),
            "reply_zh": details.get("reply_zh", ""),
            "pronunciation_note": details.get("pronunciation_note", ""),
            "feedback_skipped": bool(details.get("feedback_skipped", False)),
            "is_opening": bool(details.get("is_opening", False)),
        })
    return {"code": 0, "message": "ok", "data": {
        "conversation_id": conv_id,
        "target_words": target,
        "messages": messages,
        "used_target_words": [word for word in target if word in used],
        "scenario": conversation.scenario,
        "role": conversation.role_name,
        "cefr_level": conversation.cefr_level,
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
