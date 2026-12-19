import json
import uuid

from fastapi import APIRouter, Depends, File, Form, UploadFile
from sqlalchemy import or_
from sqlalchemy.orm import Session

from app.api.deps import get_current_user
from app.core.exceptions import AppBusinessError
from app.database.session import get_db
from app.models.all_models import ExamAttemptModel, ExamPaperModel, UserModel, WrongQuestionModel
from app.schemas.exam_schemas import (
    ExamAttemptCreateRequest,
    ExamAttemptSaveAnswersRequest,
    ExamAttemptSubmitRequest,
    WrongQuestionReviewRequest,
)
from app.services.exam_service import EXAM_SYSTEMS, parse_uploaded_paper, score_attempt

router = APIRouter(prefix="/exams", tags=["Exams"])


def _visible_paper(db: Session, paper_id: str, user_id: str) -> ExamPaperModel:
    row = db.get(ExamPaperModel, paper_id)
    if row is None or (row.owner_user_id is not None and row.owner_user_id != user_id):
        raise AppBusinessError(40403, "Exam paper not found", status_code=404)
    return row


@router.get("/systems")
def list_exam_systems():
    return {"code": 0, "message": "ok", "data": EXAM_SYSTEMS}


@router.get("/papers")
def list_papers(system_id: str = "", year: int = 0, user: UserModel = Depends(get_current_user),
                db: Session = Depends(get_db)):
    q = db.query(ExamPaperModel).filter(
        or_(ExamPaperModel.owner_user_id.is_(None), ExamPaperModel.owner_user_id == user.id)
    )
    if system_id:
        q = q.filter(ExamPaperModel.system_id == system_id)
    if year > 0:
        q = q.filter(ExamPaperModel.year == year)
    rows = q.order_by(ExamPaperModel.year.desc()).all()
    items = [
        {
            "id": r.id,
            "system_id": r.system_id,
            "year": r.year,
            "month": r.month,
            "paper_no": r.paper_no,
            "title": r.title,
            "source_type": r.source_type,
            "duration_min": r.duration_min,
            "total_score": r.total_score,
            "is_private": r.owner_user_id is not None,
        }
        for r in rows
    ]
    return {"code": 0, "message": "ok", "data": items}


@router.get("/papers/{paper_id}")
def get_paper(paper_id: str, user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    row = _visible_paper(db, paper_id, user.id)
    return {"code": 0, "message": "ok", "data": json.loads(row.payload_json)}


@router.post("/papers/import")
async def import_paper(
    file: UploadFile = File(...),
    system_id: str = Form("KAOYAN_1"),
    year: int = Form(2024),
    title: str = Form(""),
    preview_only: bool = Form(False),
    user: UserModel = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    max_bytes = 16 * 1024 * 1024
    raw = await file.read(max_bytes + 1)
    if len(raw) > max_bytes:
        raise AppBusinessError(41320, "试卷文件最大为 16 MB。", 413)
    payload = parse_uploaded_paper(file.filename or "paper.json", raw, system_id, year, title)
    paper_id = payload["id"]
    q_count = sum(len(s.get("questions", [])) for s in payload["sections"])
    result = {"code": 0, "message": "ok",
              "data": {"paper_id": paper_id, "parsed_questions_count": q_count, "paper": payload}}
    if preview_only:
        return result
    row = ExamPaperModel(
        id=paper_id,
        owner_user_id=user.id,
        system_id=payload.get("system_id", system_id),
        year=payload.get("year", year),
        month=payload.get("month", 12),
        paper_no=payload.get("paper_no", 1),
        title=payload.get("title", file.filename or "Imported Paper"),
        source_type=payload["source_type"],
        duration_min=payload.get("duration_min", 120),
        total_score=payload.get("total_score", 100.0),
        payload_json=json.dumps(payload, ensure_ascii=False),
    )
    existing = db.get(ExamPaperModel, paper_id)
    if existing is not None and existing.owner_user_id not in (None, user.id):
        raise AppBusinessError(40922, "试卷编号已被占用。", 409)
    db.merge(row)
    db.commit()
    return result


@router.post("/attempts")
def create_attempt(req: ExamAttemptCreateRequest, user: UserModel = Depends(get_current_user),
                   db: Session = Depends(get_db)):
    if req.paper_id:
        _visible_paper(db, req.paper_id, user.id)
    attempt_id = str(uuid.uuid4())
    row = ExamAttemptModel(id=attempt_id, user_id=user.id, paper_id=req.paper_id or "", mode=req.mode,
                           answers_json="{}")
    db.add(row)
    db.commit()
    return {"code": 0, "message": "ok", "data": {"attempt_id": attempt_id}}


@router.post("/attempts/{attempt_id}/answers")
def save_attempt_answers(attempt_id: str, req: ExamAttemptSaveAnswersRequest,
                         user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    row = db.get(ExamAttemptModel, attempt_id)
    if not row or row.user_id != user.id:
        raise AppBusinessError(40404, "Attempt not found", status_code=404)
    cur = json.loads(row.answers_json or "{}")
    for ans in req.answers:
        cur[ans.question_id] = ans.user_answer
    row.answers_json = json.dumps(cur, ensure_ascii=False)
    db.commit()
    return {"code": 0, "message": "ok", "data": {"saved_count": len(cur)}}


@router.post("/attempts/{attempt_id}/submit")
def submit_attempt(attempt_id: str, req: ExamAttemptSubmitRequest,
                   user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    row = db.get(ExamAttemptModel, attempt_id)
    if not row or row.user_id != user.id:
        raise AppBusinessError(40404, "Attempt not found", status_code=404)
    if row.submitted_at > 0:
        return {"code": 0, "message": "ok",
                "data": {"attempt_id": row.id, "objective_score": row.objective_score,
                         "subjective_est_score": row.subjective_est_score, "elapsed_sec": row.elapsed_sec,
                         "results": [], "already_submitted": True}}
    answers_map = json.loads(row.answers_json or "{}")
    for ans in req.answers:
        answers_map[ans.question_id] = ans.user_answer
    result = score_attempt(db, row, answers_map, req.elapsed_sec, user.id)
    return {"code": 0, "message": "ok", "data": result}


@router.get("/wrong-questions")
def list_wrong_questions(system_id: str = "", user: UserModel = Depends(get_current_user),
                         db: Session = Depends(get_db)):
    q = db.query(WrongQuestionModel).filter(WrongQuestionModel.user_id == user.id)
    if system_id:
        q = q.filter(WrongQuestionModel.system_id == system_id)
    rows = q.order_by(WrongQuestionModel.wrong_count.desc()).all()
    items = [
        {
            "question_id": r.question_id,
            "system_id": r.system_id,
            "paper_year": r.paper_year,
            "question_type": r.question_type,
            "wrong_count": r.wrong_count,
            "last_user_answer": r.last_user_answer,
            "ai_diagnosis": r.ai_diagnosis,
            "is_resolved": r.is_resolved,
        }
        for r in rows
    ]
    return {"code": 0, "message": "ok", "data": items}


@router.post("/wrong-questions/review")
def review_wrong_question(req: WrongQuestionReviewRequest, user: UserModel = Depends(get_current_user),
                          db: Session = Depends(get_db)):
    row = db.get(WrongQuestionModel, (user.id, req.question_id))
    if not row:
        raise AppBusinessError(40405, "Wrong question not found", status_code=404)
    if req.is_correct:
        row.is_resolved = True
    else:
        row.wrong_count += 1
        row.last_user_answer = req.user_answer
    db.commit()
    return {"code": 0, "message": "ok", "data": {"question_id": row.question_id,
                                                 "is_resolved": row.is_resolved}}
