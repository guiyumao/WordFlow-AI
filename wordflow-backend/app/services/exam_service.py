import json
import re
import uuid
from pathlib import Path
from typing import Any
from sqlalchemy.orm import Session

from app.core.exceptions import AppBusinessError
from app.models.all_models import ExamAttemptModel, ExamPaperModel, WrongQuestionModel

EXAM_SYSTEMS = json.loads(
    (Path(__file__).resolve().parents[1] / "exam_systems.json").read_text(encoding="utf-8")
)


def parse_uploaded_paper(filename: str, raw_bytes: bytes, system_id: str, year: int, title: str) -> dict[str, Any]:
    """
    Parses user-uploaded JSON, PDF, or Word (.docx) exam material into a structured paper payload.
    Never fabricates answers; missing answers are marked UNVERIFIED.
    """
    lower = filename.lower()
    if lower.endswith(".json"):
        try:
            payload = json.loads(raw_bytes.decode("utf-8-sig"))
            if not isinstance(payload, dict):
                raise ValueError("试卷需为 JSON 对象")
            payload.setdefault("system_id", system_id)
            payload.setdefault("year", year)
            payload.setdefault("title", title or filename)
            return normalize_paper(payload)
        except (ValueError, TypeError) as exc:
            raise AppBusinessError(42220, "无法解析 JSON 试卷，请核对题目与字段。", 422) from exc

    try:
        if lower.endswith(".pdf"):
            import fitz  # PyMuPDF
            with fitz.open(stream=raw_bytes, filetype="pdf") as doc:
                extracted_text = "\n".join(page.get_text(sort=True) for page in doc)
        elif lower.endswith(".docx"):
            import io
            import docx
            doc = docx.Document(io.BytesIO(raw_bytes))
            extracted_text = "\n".join(p.text for p in doc.paragraphs if p.text.strip())
        else:
            raise AppBusinessError(41520, "请选择 JSON、PDF 或 DOCX 试卷。", 415)
    except (RuntimeError, ValueError, OSError) as exc:
        raise AppBusinessError(42221, "文档无法读取，请检查文件格式。", 422) from exc

    questions = extract_questions(extracted_text)
    if not questions:
        raise AppBusinessError(42221, "未提取到编号题目。扫描件请先识别文本，或整理成 JSON 后导入。", 422)
    return normalize_paper({
        "system_id": system_id,
        "year": year,
        "title": title or filename,
        "source_type": "USER_IMPORTED",
        "sections": [
            {
                "section_type": "READING",
                "title": "文档提取题目",
                "section_order": 1,
                "passage_text": extracted_text[:60000],
                "questions": questions,
            }
        ],
    })


def extract_questions(text: str) -> list[dict[str, Any]]:
    question_pattern = re.compile(r"^\s*(\d{1,3})[.．、)）]\s*(\S.*)$")
    option_pattern = re.compile(r"(?<!\S)([A-H])[.．、)）]\s+(?=\S)")
    questions = []
    lines = text.splitlines()
    matches = [(index, match) for index, line in enumerate(lines) if (match := question_pattern.match(line))]
    for index, (start, label) in enumerate(matches):
        end = matches[index + 1][0] if index + 1 < len(matches) else len(lines)
        raw_question = "\n".join([label.group(2), *lines[start + 1:end]]).strip()
        options = list(option_pattern.finditer(raw_question))
        stem = raw_question[:options[0].start()].strip() if len(options) >= 2 else raw_question
        questions.append({
            "question_no": int(label.group(1)),
            "question_type": "SINGLE_CHOICE" if len(options) >= 2 else "SUBJECTIVE",
            "stem": stem,
            "score": 0.0,
            "options": [
                raw_question[match.start():options[i + 1].start() if i + 1 < len(options) else len(raw_question)].strip()
                for i, match in enumerate(options)
            ] if len(options) >= 2 else [],
            "answer_status": "UNVERIFIED",
        })
    return questions


def normalize_paper(payload: dict[str, Any]) -> dict[str, Any]:
    source = payload.get("source_type", "USER_IMPORTED")
    if source not in {"OFFICIAL_PAST_PAPER", "AI_PRACTICE", "USER_IMPORTED"}:
        raise ValueError("invalid source")
    payload["source_type"] = source
    payload.setdefault("id", str(uuid.uuid4()))
    system = next((system for system in EXAM_SYSTEMS if system["id"] == payload["system_id"]), None)
    payload.setdefault("duration_min", system["default_duration_min"] if system else 60)
    payload.setdefault("total_score", system["total_score"] if system else 100.0)
    sections = payload.get("sections")
    if not isinstance(sections, list) or not sections:
        raise ValueError("missing sections")
    seen = set()
    for section in sections:
        if not isinstance(section, dict) or not isinstance(section.get("questions"), list):
            raise ValueError("invalid section")
        section.setdefault("id", str(uuid.uuid4()))
        for question in section["questions"]:
            if not isinstance(question, dict) or not isinstance(question.get("stem"), str) or not question["stem"].strip():
                raise ValueError("invalid question")
            qid = question.setdefault("id", str(uuid.uuid4()))
            if not isinstance(qid, str) or not qid or qid in seen:
                raise ValueError("invalid or duplicate question ID")
            seen.add(qid)
            question["answer_status"] = answer_status(source, question)
            question["source_type"] = source
    if not seen:
        raise ValueError("missing questions")
    return payload


def answer_status(source: str, question: dict[str, Any]) -> str:
    status = question.get("answer_status", "UNVERIFIED")
    answer = question.get("correct_answer") or ""
    if not isinstance(answer, str) or not answer.strip():
        return "UNVERIFIED"
    if status == "OFFICIAL_VERIFIED":
        return "OFFICIAL_VERIFIED" if source == "OFFICIAL_PAST_PAPER" else "UNVERIFIED"
    if status == "PRACTICE_KEY" and source == "AI_PRACTICE":
        return status
    return "AI_ESTIMATED" if status == "AI_ESTIMATED" else "UNVERIFIED"


def score_attempt(db: Session, attempt: ExamAttemptModel, answers_map: dict[str, str], elapsed_sec: int,
                  user_id: str) -> dict[str, Any]:
    paper = db.get(ExamPaperModel, attempt.paper_id) if attempt.paper_id else None
    objective_score = 0.0
    results = []

    if paper:
        payload = json.loads(paper.payload_json)
        for sec in payload.get("sections", []):
            for q in sec.get("questions", []):
                qid = q["id"]
                user_ans = answers_map.get(qid, "").strip()
                correct_ans = (q.get("correct_answer") or "").strip()
                ans_status = answer_status(paper.source_type, q)
                q_type = q.get("question_type", "SINGLE_CHOICE")
                is_correct = None
                if q_type != "SUBJECTIVE" and ans_status in {"OFFICIAL_VERIFIED", "PRACTICE_KEY"}:
                    is_correct = user_ans.upper() == correct_ans.upper()
                    if is_correct:
                        objective_score += float(q.get("score", 0.0))
                    elif user_ans:
                        _upsert_wrong_question(db, user_id, qid, paper.system_id, paper.year, q_type, user_ans)

                results.append({
                    "question_id": qid,
                    "user_answer": user_ans,
                    "correct_answer": correct_ans,
                    "answer_status": ans_status,
                    "is_correct": is_correct,
                })

    attempt.objective_score = objective_score
    attempt.elapsed_sec = elapsed_sec
    attempt.answers_json = json.dumps(answers_map, ensure_ascii=False)
    import time
    attempt.submitted_at = int(time.time() * 1000)
    db.commit()

    return {
        "attempt_id": attempt.id,
        "objective_score": objective_score,
        "subjective_est_score": 0.0,
        "subjective_note": "主观题如需 AI 参考估分，请在解析页触发 AI 批改（仅作参考，非官方成绩）",
        "elapsed_sec": elapsed_sec,
        "results": results,
    }


def _upsert_wrong_question(db: Session, user_id: str, question_id: str, system_id: str, year: int,
                           q_type: str, user_ans: str) -> None:
    import time
    now_ms = int(time.time() * 1000)
    existing = db.get(WrongQuestionModel, (user_id, question_id))
    if existing:
        existing.wrong_count += 1
        existing.last_user_answer = user_ans
        existing.is_resolved = False
        existing.updated_at = now_ms
    else:
        db.add(WrongQuestionModel(
            user_id=user_id,
            question_id=question_id,
            system_id=system_id,
            paper_year=year,
            question_type=q_type,
            wrong_count=1,
            last_user_answer=user_ans,
            is_resolved=False,
            updated_at=now_ms,
        ))
