import json
from io import BytesIO

import docx
import fitz
from fastapi.testclient import TestClient
import pytest
from app.main import app
from tests.auth_helpers import register


def test_exam_systems_and_import_and_attempt():
    with TestClient(app) as client:
        client = register(client)
        sys_resp = client.get("/api/v1/exams/systems")
        assert sys_resp.status_code == 200
        systems = sys_resp.json()["data"]
        assert any(s["id"] == "KAOYAN_1" for s in systems)
        assert any(s["id"] == "CET4" for s in systems)

        sample_paper = {
            "id": "paper-test-2023",
            "system_id": "KAOYAN_1",
            "year": 2023,
            "month": 12,
            "paper_no": 1,
            "title": "2023年考研英语（一）模拟测试卷",
            "source_type": "AI_PRACTICE",
            "duration_min": 180,
            "total_score": 100.0,
            "sections": [
                {
                    "id": "sec-1",
                    "section_type": "READING",
                    "title": "Reading Comprehension Part A",
                    "section_order": 1,
                    "time_limit_min": 20,
                    "passage_text": "Modern learners must address subtle obstacles with a resilient attitude.",
                    "questions": [
                        {
                            "id": "q-101",
                            "question_no": 1,
                            "question_type": "SINGLE_CHOICE",
                            "stem": "What does 'address' mean in the passage?",
                            "score": 2.0,
                            "options": ["A. Write a letter", "B. Handle or deal with", "C. Ignore", "D. Postpone"],
                            "correct_answer": "B",
                            "answer_status": "PRACTICE_KEY",
                        }
                    ],
                }
            ],
        }

        import_resp = client.post(
            "/api/v1/exams/papers/import",
            files={"file": ("test_paper.json", json.dumps(sample_paper).encode("utf-8"), "application/json")},
            data={"system_id": "KAOYAN_1", "year": "2023", "title": "2023测试卷"},
        )
        assert import_resp.status_code == 200
        assert import_resp.json()["data"]["parsed_questions_count"] == 1

        att_resp = client.post("/api/v1/exams/attempts", json={"paper_id": "paper-test-2023", "mode": "FULL_EXAM"})
        assert att_resp.status_code == 200
        attempt_id = att_resp.json()["data"]["attempt_id"]

        # Submit wrong answer first to verify wrong_question collection
        sub_resp = client.post(
            f"/api/v1/exams/attempts/{attempt_id}/submit",
            json={"elapsed_sec": 120, "answers": [{"question_id": "q-101", "user_answer": "A", "time_spent_sec": 30}]},
        )
        assert sub_resp.status_code == 200
        assert sub_resp.json()["data"]["objective_score"] == 0.0

        wq_resp = client.get("/api/v1/exams/wrong-questions?system_id=KAOYAN_1")
        assert wq_resp.status_code == 200
        assert any(w["question_id"] == "q-101" for w in wq_resp.json()["data"])

        correct = client.post("/api/v1/exams/attempts", json={"paper_id": "paper-test-2023", "mode": "FULL_EXAM"})
        correct_id = correct.json()["data"]["attempt_id"]
        graded = client.post(
            f"/api/v1/exams/attempts/{correct_id}/submit",
            json={"elapsed_sec": 30, "answers": [{"question_id": "q-101", "user_answer": "B", "time_spent_sec": 30}]},
        )
        assert graded.json()["data"]["objective_score"] == 2.0


@pytest.mark.parametrize("suffix,system_id", [("pdf", "CET4"), ("docx", "KAOYAN_1")])
def test_document_preview_extracts_questions_without_claiming_official_answers(suffix, system_id):
    lines = ["1. What did the student do?", "A. Read a book", "B. Wrote a report"]
    if suffix == "pdf":
        with fitz.open() as document:
            document.new_page().insert_text((72, 72), "\n".join(lines))
            content = document.tobytes()
    else:
        document = docx.Document()
        for line in lines:
            document.add_paragraph(line)
        buffer = BytesIO()
        document.save(buffer)
        content = buffer.getvalue()

    with TestClient(app) as client:
        client = register(client)
        preview = client.post(
            "/api/v1/exams/papers/import",
            files={"file": (f"sample.{suffix}", content)},
            data={"system_id": system_id, "preview_only": True},
        )
        assert preview.status_code == 200
        paper = preview.json()["data"]["paper"]
        assert paper["source_type"] == "USER_IMPORTED"
        assert paper["system_id"] == system_id
        assert paper["duration_min"] == (125 if system_id == "CET4" else 180)
        question = paper["sections"][0]["questions"][0]
        assert question["stem"] == "What did the student do?"
        assert len(question["options"]) == 2
        assert question["answer_status"] == "UNVERIFIED"
        assert client.get(f"/api/v1/exams/papers/{paper['id']}").status_code == 404

def test_ai_exam_explain_unverified_disclaimer():
    with TestClient(app) as client:
        client = register(client)
        resp = client.post(
            "/api/v1/ai/exam/explain",
            json={
                "question_id": "q-unverified",
                "question_stem": "Which statement is true?",
                "options": ["A. Yes", "B. No"],
                "passage": "Sample passage.",
                "official_answer": "",
                "answer_status": "UNVERIFIED",
            },
        )
        assert resp.status_code == 200
        data = resp.json()["data"]
        assert "缺少官方核实" in data["disclaimer_zh"]
