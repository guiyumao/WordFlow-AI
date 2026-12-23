"""Generate reproducible, self-authored P13 import samples (JSON/PDF/DOCX).

All passages/questions are original WordFlow test fixtures, not real exam papers.
"""
from __future__ import annotations

import json
from pathlib import Path

OUT = Path(__file__).resolve().parents[2] / "docs" / "acceptance" / "P13" / "import-samples"
OUT.mkdir(parents=True, exist_ok=True)

PDF_TEXT = """Ocean Plastic

Plastic waste in the ocean harms fish and seabirds. Coastal cities can reduce plastic waste by improving recycling.

1. What is the main idea of the passage?
A. Ocean plastic harms wildlife and recycling can help.
B. Plastic waste is harmless to seabirds.
C. Coastal cities should stop recycling.
D. Fish produce plastic in the ocean.
Answer: A
Explanation: The passage states that plastic harms fish and seabirds and recycling can reduce waste.

2. How can coastal cities reduce plastic waste?
A. By improving recycling.
B. By banning all fishing.
C. By removing seabirds.
D. By producing more plastic.
Answer: A
Explanation: The passage says improving recycling reduces plastic waste.
"""
DOCX_TEXT = """Sleep and Memory

Sleep helps the brain store new memories. Students who sleep regularly often remember lessons better.

1. What does sleep help the brain do?
A. Forget all lessons.
B. Store new memories.
C. Remove the need for study.
D. Stop learning.
Answer: B
Explanation: The passage says sleep helps the brain store new memories.

2. Who may remember lessons better?
A. Students who never sleep.
B. Students who sleep regularly.
C. Only teachers.
D. Nobody.
Answer: B
Explanation: The passage links regular sleep with better memory of lessons.
"""

JSON_PAPER = {
    "title": "Original JSON Sample: Wind Power",
    "system_id": "CET4",
    "duration_min": 20,
    "source_type": "ORIGINAL_MOCK",
    "license_status": "SELF_AUTHORED",
    "source_note": "WordFlow P13 self-authored fixture; not a real exam paper",
    "authorization_note": "Self-authored original content",
    "sections": [{
        "type": "READING", "title": "Reading Part",
        "passage": {"title": "Wind Power", "paragraphs": [
            "Wind power is a renewable source of energy. It can reduce carbon emissions in cities.",
            "Many countries now invest in wind infrastructure. However, wind supply changes with weather.",
        ]},
        "questions": [
            {"id": "j1", "type": "single_choice", "stem": "What is the main idea of the passage?",
             "options": [{"key": "A", "text": "Wind power is renewable but its supply varies."},
                         {"key": "B", "text": "Wind power cannot be used in cities."},
                         {"key": "C", "text": "Weather has no effect on wind."},
                         {"key": "D", "text": "Carbon emissions are unrelated to wind."}],
             "correct_answer": "A", "score": 2, "knowledge_point": "reading.main_idea", "difficulty": 2,
             "explanation": "The passage calls wind power renewable and says supply changes with weather.",
             "evidence": {"paragraph": 0, "quote": "Wind power is a renewable source of energy."},
             "answer_status": "verified", "explanation_status": "verified"},
            {"id": "j2", "type": "single_choice", "stem": "Why do countries invest in wind infrastructure?",
             "options": [{"key": "A", "text": "To increase emissions."},
                         {"key": "B", "text": "To use a renewable energy source."},
                         {"key": "C", "text": "To control the weather."},
                         {"key": "D", "text": "To stop all city traffic."}],
             "correct_answer": "B", "score": 2, "knowledge_point": "reading.detail", "difficulty": 2,
             "explanation": "Wind power is described as a renewable source of energy.",
             "evidence": {"paragraph": 0, "quote": "Wind power is a renewable source of energy."},
             "answer_status": "verified", "explanation_status": "verified"},
        ],
    }],
}

(OUT / "p13-original-json.json").write_text(json.dumps(JSON_PAPER, ensure_ascii=False, indent=2), encoding="utf-8")

import fitz  # noqa: E402

pdf = fitz.open()
page = pdf.new_page()
y = 40
for line in PDF_TEXT.splitlines():
    page.insert_text((40, y), line, fontsize=9)
    y += 13
pdf.save(str(OUT / "p13-original-pdf.pdf"))
pdf.close()

import docx  # noqa: E402

doc = docx.Document()
for line in DOCX_TEXT.splitlines():
    if line.strip():
        doc.add_paragraph(line)
doc.save(str(OUT / "p13-original-docx.docx"))

(OUT / "p13-broken.json").write_bytes(b"{bad json")
(OUT / "p13-broken.pdf").write_bytes(b"%PDF-1.4 broken")
(OUT / "p13-broken.docx").write_bytes(b"PK\x03\x04 broken zip")
print("generated", sorted(p.name for p in OUT.iterdir()))