"""Coaching API: mastery, per-word diagnosis, confusable pairs, immersion challenges."""

import json
import time
import uuid

from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from app.api.deps import get_current_user
from app.core.exceptions import AppBusinessError
from app.database.session import get_db
from app.models.all_models import (
    MasteryEvidenceModel,
    SceneChallengeModel,
    SceneChallengeTurnModel,
    UserModel,
    UserWordProgressModel,
)
from app.schemas.coach_schemas import ChallengeStartIn, ChallengeTurnIn, EvidenceIn
from app.services.coach import diagnosis as coach_diagnosis
from app.services.coach import mastery as coach_mastery
from app.services.coach import scenario as coach_scenario

router = APIRouter(prefix="/coach", tags=["AI Coach"])

DIMENSION_KEYS = set(coach_mastery.DIMENSION_KEYS)


def _now() -> int:
    return int(time.time() * 1000)


def _evidence(db: Session, user_id: str, word_id: int, word_text: str = "") -> list[MasteryEvidenceModel]:
    """Evidence for one word, matched by id or by text.

    A scenario turn only knows the word's spelling, so usage evidence is written with
    ``word_id=0`` and the text; without the text match that success would vanish from the
    word's own mastery page.
    """
    query = db.query(MasteryEvidenceModel).filter(MasteryEvidenceModel.user_id == user_id)
    if word_text:
        query = query.filter(
            (MasteryEvidenceModel.word_id == word_id)
            | (MasteryEvidenceModel.word_text == word_text.strip().lower()))
    else:
        query = query.filter(MasteryEvidenceModel.word_id == word_id)
    return query.order_by(MasteryEvidenceModel.created_at.asc()).all()


def _progress(db: Session, user_id: str, word_id: int):
    return (db.query(UserWordProgressModel)
            .filter(UserWordProgressModel.user_id == user_id,
                    UserWordProgressModel.word_id == word_id)
            .first())


def _word_text(db: Session, user_id: str, word_id: int, given: str) -> str:
    if given:
        return given
    progress = _progress(db, user_id, word_id)
    if progress is not None and progress.word_text:
        return progress.word_text
    rows = _evidence(db, user_id, word_id)
    return rows[-1].word_text if rows else ""


@router.post("/evidence")
def record_evidence(req: EvidenceIn, user: UserModel = Depends(get_current_user),
                    db: Session = Depends(get_db)):
    """One graded attempt. The client posts after a dictation, a listening drill, etc."""
    if req.dimension not in DIMENSION_KEYS:
        raise AppBusinessError(40001, "未知的能力维度：" + req.dimension, 400)
    if req.word_id <= 0:
        raise AppBusinessError(40002, "缺少单词编号。", 400)
    duplicate = False
    stamp = _now()
    attempt_id = (req.attempt_id or "").strip()[:64]
    if attempt_id:
        duplicate = (db.query(MasteryEvidenceModel)
                     .filter(MasteryEvidenceModel.user_id == user.id,
                             MasteryEvidenceModel.attempt_id == attempt_id)
                     .first() is not None)
    # 答题时间以设备为准：离线补齐时服务端收到的时间可能晚好几天，按接收时间
    # 记账会把同一晚的练习拆到不同日期，也会把跨天证据压成一天。
    answered_at = int(req.answered_at or 0)
    if answered_at <= 0 or answered_at > stamp + 300_000 or answered_at < 946684800000:
        answered_at = stamp
    if not duplicate:
        db.add(MasteryEvidenceModel(
            id=str(uuid.uuid4()),
            user_id=user.id,
            word_id=req.word_id,
            word_text=(req.word_text or "").strip().lower(),
            dimension=req.dimension,
            outcome=bool(req.outcome),
            hint_used=bool(req.hint_used),
            answered_text=(req.answered_text or "")[:250],
            detail=json.dumps(req.detail, ensure_ascii=False)[:2000],
            attempt_id=attempt_id,
            answered_at=answered_at,
            created_at=answered_at,
        ))
    db.commit()
    rows = _evidence(db, user.id, req.word_id, req.word_text)
    return {"code": 0, "message": "ok",
            "data": {**coach_mastery.summarize(rows, req.word_id,
                                               _word_text(db, user.id, req.word_id, req.word_text),
                                               _progress(db, user.id, req.word_id)),
                     "duplicate": duplicate}}


@router.get("/words/{word_id}/mastery")
def word_mastery(word_id: int, word_text: str = Query(default=""),
                 user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    text = _word_text(db, user.id, word_id, word_text)
    rows = _evidence(db, user.id, word_id, text)
    data = coach_mastery.summarize(rows, word_id, text, _progress(db, user.id, word_id))
    return {"code": 0, "message": "ok", "data": data}


@router.get("/words/{word_id}/diagnosis")
def word_diagnosis(word_id: int, word_text: str = Query(default=""),
                   known_words: str = Query(default=""),
                   user: UserModel = Depends(get_current_user),
                   db: Session = Depends(get_db)):
    text = _word_text(db, user.id, word_id, word_text)
    rows = _evidence(db, user.id, word_id, text)
    known = [word for word in known_words.split(",") if word.strip()]
    data = coach_diagnosis.diagnose(rows, text, word_id,
                                    _progress(db, user.id, word_id), known)
    data["confusion_from_evidence"] = coach_diagnosis.confusion_from_evidence(rows, text)
    return {"code": 0, "message": "ok", "data": data}


@router.get("/confusables")
def confusables(words: str = Query(default=""),
                user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    """Pairs the learner keeps mixing, from the words they actually study."""
    supplied = [word for word in words.split(",") if word.strip()]
    if not supplied:
        supplied = list({row.word_text for row in db.query(MasteryEvidenceModel)
                         .filter(MasteryEvidenceModel.user_id == user.id)
                         .all() if row.word_text})
    pairs = coach_diagnosis.find_confusables(supplied)
    return {"code": 0, "message": "ok",
            "data": {"words": len({word.lower() for word in supplied if word.strip()}),
                     "pairs": pairs}}


FUNCTION_WORDS = {"the", "and", "for", "but", "you", "have", "not", "all", "any",
                  "can", "was", "were", "are", "his", "her", "its", "our", "their"}


def _widen_targets(db: Session, user: UserModel, words: list[str]) -> list[str]:
    """A single word makes a challenge that ends after one sentence.

    Pad short lists with words this learner already met, so the drill is a real
    three-sentence conversation instead of a one-shot pass that inflates usage evidence.
    Words the caller passed are always kept; padding never replaces them.
    """
    cleaned, seen = [], set()
    for word in words:
        text = (word or "").strip()
        if not text or text.lower() in seen:
            continue
        seen.add(text.lower())
        cleaned.append(text)
    if len(cleaned) >= 3:
        return cleaned[:3]
    history = (db.query(UserWordProgressModel)
               .filter(UserWordProgressModel.user_id == user.id)
               .order_by(UserWordProgressModel.id.desc())
               .limit(40)
               .all())
    for row in history:
        text = (row.word_text or "").strip()
        if len(cleaned) >= 3:
            break
        if not text or len(text) < 3 or text.lower() in seen:
            continue
        if text.lower() in FUNCTION_WORDS:
            continue
        seen.add(text.lower())
        cleaned.append(text)
    return cleaned


@router.post("/challenges")
def start_challenge(req: ChallengeStartIn, user: UserModel = Depends(get_current_user),
                    db: Session = Depends(get_db)):
    if not req.target_words:
        raise AppBusinessError(40003, "先选几个今天学过的词再开始挑战。", 400)
    widened = _widen_targets(db, user, req.target_words)
    challenge = coach_scenario.build_challenge(widened, req.scenario, req.cefr_level)
    challenge_id = str(uuid.uuid4())
    db.add(SceneChallengeModel(
        id=challenge_id,
        user_id=user.id,
        scenario=challenge["scenario"],
        role_name=challenge["role"],
        place=challenge["place"],
        cefr_level=challenge["cefr_level"],
        target_words_json=json.dumps(challenge["target_words"], ensure_ascii=False),
        tasks_json=json.dumps(challenge["tasks"], ensure_ascii=False),
        status="active",
        created_at=_now(),
    ))
    db.add(SceneChallengeTurnModel(
        id=str(uuid.uuid4()), challenge_id=challenge_id, sender="AI",
        text=challenge["opening"], evaluation_json="{}", created_at=_now()))
    db.commit()
    seeded = {word.lower() for word in req.target_words}
    extras = [word for word in challenge["target_words"] if word.lower() not in seeded]
    return {"code": 0, "message": "ok",
            "data": {"challenge_id": challenge_id, "extra_words": extras, **challenge}}


def _challenge_or_404(db: Session, challenge_id: str, user_id: str) -> SceneChallengeModel:
    challenge = db.get(SceneChallengeModel, challenge_id)
    if challenge is None or challenge.user_id != user_id:
        raise AppBusinessError(40407, "挑战不存在或不属于当前账号。", 404)
    return challenge


def _used_so_far(db: Session, challenge: SceneChallengeModel, targets: list[str]) -> list[str]:
    turns = (db.query(SceneChallengeTurnModel)
             .filter(SceneChallengeTurnModel.challenge_id == challenge.id,
                     SceneChallengeTurnModel.sender == "USER")
             .order_by(SceneChallengeTurnModel.created_at.asc())
             .all())
    credited: set[str] = set()
    for turn in turns:
        # Only turns that were actually credited count; a rejected "bank bank bank bank"
        # must not make the challenge look half solved.
        try:
            data = json.loads(turn.evaluation_json or "{}")
        except (TypeError, ValueError):
            continue
        for word in data.get("used_now") or []:
            if word in targets:
                credited.add(word)
    return [word for word in targets if word in credited]


@router.post("/challenges/{challenge_id}/turns")
def challenge_turn(challenge_id: str, req: ChallengeTurnIn,
                   user: UserModel = Depends(get_current_user),
                   db: Session = Depends(get_db)):
    challenge = _challenge_or_404(db, challenge_id, user.id)
    targets = json.loads(challenge.target_words_json or "[]")
    already = _used_so_far(db, challenge, targets)
    template = coach_scenario.SCENARIOS.get(challenge.scenario or "", {})
    evaluation = coach_scenario.evaluate_turn(
        {"target_words": targets, "polite": True, "place": challenge.place or "",
         "place_en": template.get("place_en", "front desk"),
         "task_terms": coach_scenario.task_terms(challenge.scenario or ""),
         "hints": [task.get("hint", "") for task in json.loads(challenge.tasks_json or "[]")]},
        req.content, already)
    newly = [word for word in evaluation["used_total"] if word not in already]
    stamp = _now()

    def _known_word_id(word: str) -> int:
        progress = (db.query(UserWordProgressModel)
                    .filter(UserWordProgressModel.user_id == user.id,
                            UserWordProgressModel.word_text == word)
                    .first())
        return progress.word_id if progress is not None else 0

    for word in newly:
        # Usage evidence is credited once per challenge turn: repeating the same sentence
        # three times must not look like three independent successes.
        db.add(MasteryEvidenceModel(
            id=str(uuid.uuid4()), user_id=user.id,
            word_id=_known_word_id(word), word_text=word, dimension="usage", outcome=True,
            hint_used=bool(evaluation.get("hint_used")), answered_text=req.content[:250],
            detail=json.dumps({"challenge_id": challenge.id,
                               "scenario": challenge.scenario}, ensure_ascii=False),
            created_at=stamp))
    for word in evaluation.get("rejected", []):
        # Saying the word without a sentence is an attempt, not a success: it is stored
        # as a failed usage sample so the dimension shows a real accuracy.
        db.add(MasteryEvidenceModel(
            id=str(uuid.uuid4()), user_id=user.id,
            word_id=_known_word_id(word), word_text=word, dimension="usage", outcome=False,
            hint_used=False, answered_text=req.content[:250],
            detail=json.dumps({"challenge_id": challenge.id, "scenario": challenge.scenario,
                               "reason": "not-a-sentence"}, ensure_ascii=False),
            created_at=stamp))
    db.add(SceneChallengeTurnModel(
        id=str(uuid.uuid4()), challenge_id=challenge.id, sender="USER",
        text=req.content[:2000],
        evaluation_json=json.dumps(evaluation, ensure_ascii=False), created_at=stamp))
    db.add(SceneChallengeTurnModel(
        id=str(uuid.uuid4()), challenge_id=challenge.id, sender="AI",
        text=evaluation["reply"], evaluation_json="{}", created_at=stamp + 1))
    if evaluation["completed"]:
        challenge.status = "completed"
        challenge.finished_at = stamp
    db.commit()
    return {"code": 0, "message": "ok",
            "data": {"challenge_id": challenge.id, "status": challenge.status,
                     "credited": newly, **evaluation}}


@router.get("/challenges/{challenge_id}")
def challenge_state(challenge_id: str, user: UserModel = Depends(get_current_user),
                    db: Session = Depends(get_db)):
    challenge = _challenge_or_404(db, challenge_id, user.id)
    turns = (db.query(SceneChallengeTurnModel)
             .filter(SceneChallengeTurnModel.challenge_id == challenge.id)
             .order_by(SceneChallengeTurnModel.created_at.asc())
             .all())
    targets = json.loads(challenge.target_words_json or "[]")
    used = _used_so_far(db, challenge, targets)
    return {"code": 0, "message": "ok", "data": {
        "challenge_id": challenge.id,
        "scenario": challenge.scenario,
        "role": challenge.role_name,
        "place": challenge.place,
        "place_en": coach_scenario.SCENARIOS.get(challenge.scenario or "", {}).get(
            "place_en", "front desk"),
        "cefr_level": challenge.cefr_level,
        "target_words": targets,
        "tasks": json.loads(challenge.tasks_json or "[]"),
        "status": challenge.status,
        "used": used,
        "missing": [word for word in targets if word not in used],
        "turns": [{"sender": turn.sender, "text": turn.text,
                   "evaluation": json.loads(turn.evaluation_json or "{}")}
                  for turn in turns],
    }}
