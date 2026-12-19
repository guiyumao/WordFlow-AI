"""Five-dimension word mastery: what the learner can actually DO with a word.

Two systems, two jobs, kept deliberately apart:

* FSRS (``UserWordProgressModel``) decides **when** a card comes back.
* This module decides **what level** a word has reached, from graded evidence only.

A level is never granted twice in a row from effort alone. Every gate above Lv.2 needs
samples spread over at least two days and produced without a hint, because twenty
repetitions in one sitting produce a very convincing and completely false sense of
knowing a word.
"""

from datetime import UTC, datetime
from difflib import SequenceMatcher
from zoneinfo import ZoneInfo

LEVELS: tuple[tuple[str, str], ...] = (
    ("Lv.1", "初识"),
    ("Lv.2", "识记"),
    ("Lv.3", "回忆"),
    ("Lv.4", "理解"),
    ("Lv.5", "运用"),
)

DIMENSIONS: tuple[tuple[str, str], ...] = (
    ("recognition", "词义识别"),
    ("listening", "听音辨词"),
    ("spelling", "单词拼写"),
    ("reading", "语境理解"),
    ("usage", "场景运用"),
)
DIMENSION_LABELS = dict(DIMENSIONS)
DIMENSION_KEYS = tuple(key for key, _ in DIMENSIONS)

LAB_TZ = ZoneInfo("Asia/Shanghai")

# Vowels are removed before comparing two words by ear, so affect/effect and adapt/adopt
# collapse onto the same key: those are exactly the pairs learners keep mixing.
_VOWELS = set("aeiouy")


def evidence_day(millis: int) -> str:
    """Calendar day in the learner's time zone, so 23:50 and 00:10 are two days."""
    if not millis:
        return ""
    moment = datetime.fromtimestamp(millis / 1000, tz=UTC).astimezone(LAB_TZ)
    return moment.strftime("%Y-%m-%d")


def sound_key(word: str) -> str:
    text = (word or "").strip().lower()
    for source, target in (("ph", "f"), ("ck", "k"), ("qu", "k"), ("x", "ks"), ("wh", "w")):
        text = text.replace(source, target)
    skeleton = "".join(character for character in text if character.isalpha()
                       and character not in _VOWELS)
    collapsed = []
    for character in skeleton:
        if not collapsed or collapsed[-1] != character:
            collapsed.append(character)
    return "".join(collapsed)


def sounds_alike(left: str, right: str) -> bool:
    if not left or not right or left == right:
        return False
    return sound_key(left) == sound_key(right)


def looks_alike(left: str, right: str) -> bool:
    """Spelling twins: short words must differ in one or two letters, longer ones may drift."""
    if not left or not right or left == right:
        return False
    ratio = SequenceMatcher(None, left.lower(), right.lower()).ratio()
    cap = 0.72 if max(len(left), len(right)) <= 6 else 0.62
    return ratio >= cap


def _empty_dimension(key: str) -> dict:
    return {
        "id": key,
        "label": DIMENSION_LABELS[key],
        "samples": 0,
        "correct": 0,
        "no_hint": 0,
        "days": 0,
        "score": 0.0,
        "pct": 0,
        "hint_rate": 0.0,
    }


def summarize_dimensions(rows) -> dict:
    """Group raw evidence into one score per dimension.

    Laplace smoothing keeps a single lucky answer from reading as 100%: one correct out
    of one shows as 67%, not as mastery.
    """
    book = {key: _empty_dimension(key) for key in DIMENSION_KEYS}
    days: dict[str, set[str]] = {key: set() for key in DIMENSION_KEYS}
    for row in rows:
        key = getattr(row, "dimension", None) or row["dimension"]
        if key not in book:
            continue
        correct = bool(getattr(row, "outcome", None) if hasattr(row, "outcome") else row["outcome"])
        hint = bool(getattr(row, "hint_used", False) if hasattr(row, "hint_used")
                   else row.get("hint_used", False))
        created = int(getattr(row, "created_at", 0) if hasattr(row, "created_at")
                      else row.get("created_at", 0) or 0)
        stats = book[key]
        stats["samples"] += 1
        stats["correct"] += 1 if correct else 0
        stats["no_hint"] += 1 if (correct and not hint) else 0
        if created:
            days[key].add(evidence_day(created))
    for key, stats in book.items():
        stats["days"] = len(days[key])
        stats["score"] = round((stats["correct"] + 1) / (stats["samples"] + 2), 3)
        stats["pct"] = round(stats["score"] * 100)
        if stats["correct"]:
            stats["hint_rate"] = round(1 - stats["no_hint"] / stats["correct"], 3)
        else:
            stats["hint_rate"] = 0.0
    return book


def _requirement(label: str, met: bool, detail: str = "") -> dict:
    return {"label": label, "met": bool(met), "detail": detail}


def level_gates(book: dict) -> list[dict]:
    """Ordered gates. A level only opens when every earlier level already opened."""
    recognition = book["recognition"]
    listening = book["listening"]
    spelling = book["spelling"]
    reading = book["reading"]
    usage = book["usage"]

    any_evidence = sum(stats["samples"] for stats in book.values()) > 0
    gates = [
        {
            "level": 1,
            "code": LEVELS[0][0],
            "name": LEVELS[0][1],
            "requirements": [
                _requirement("完成一次学习", any_evidence,
                             f"已有 {sum(stats['samples'] for stats in book.values())} 条证据"),
            ],
        },
        {
            "level": 2,
            "code": LEVELS[1][0],
            "name": LEVELS[1][1],
            "requirements": [
                _requirement("词义识别 ≥3 次", recognition["samples"] >= 3,
                             f"当前 {recognition['samples']} 次"),
                _requirement("词义识别正确率 ≥75%", recognition["score"] >= 0.75,
                             f"当前 {recognition['pct']}%"),
                _requirement("其中 ≥2 次无提示", recognition["no_hint"] >= 2,
                             f"当前 {recognition['no_hint']} 次"),
            ],
        },
        {
            "level": 3,
            "code": LEVELS[2][0],
            "name": LEVELS[2][1],
            "requirements": [
                _requirement("独立拼写 ≥3 次", spelling["samples"] >= 3,
                             f"当前 {spelling['samples']} 次"),
                _requirement("拼写正确率 ≥70%", spelling["score"] >= 0.70,
                             f"当前 {spelling['pct']}%"),
                _requirement("其中 ≥2 次无提示", spelling["no_hint"] >= 2,
                             f"当前 {spelling['no_hint']} 次"),
                _requirement("拼写证据跨 ≥2 天", spelling["days"] >= 2,
                             f"当前 {spelling['days']} 天"),
            ],
        },
        {
            "level": 4,
            "code": LEVELS[3][0],
            "name": LEVELS[3][1],
            "requirements": [
                _requirement("听音辨词 ≥3 次", listening["samples"] >= 3,
                             f"当前 {listening['samples']} 次"),
                _requirement("听音辨词正确率 ≥70%", listening["score"] >= 0.70,
                             f"当前 {listening['pct']}%"),
                _requirement("词义识别正确率 ≥85%", recognition["score"] >= 0.85,
                             f"当前 {recognition['pct']}%"),
                _requirement("听音证据跨 ≥2 天", listening["days"] >= 2,
                             f"当前 {listening['days']} 天"),
                _requirement("语境理解 ≥3 次", reading["samples"] >= 3,
                             f"当前 {reading['samples']} 次"),
                _requirement("语境理解正确率 ≥70%", reading["score"] >= 0.70,
                             f"当前 {reading['pct']}%"),
                _requirement("语境理解跨 ≥2 天", reading["days"] >= 2,
                             f"当前 {reading['days']} 天"),
            ],
        },
        {
            "level": 5,
            "code": LEVELS[4][0],
            "name": LEVELS[4][1],
            "requirements": [
                _requirement("场景中正确使用 ≥3 次", usage["samples"] >= 3,
                             f"当前 {usage['samples']} 次"),
                _requirement("场景运用正确率 ≥75%", usage["score"] >= 0.75,
                             f"当前 {usage['pct']}%"),
                _requirement("其中 ≥2 次无提示", usage["no_hint"] >= 2,
                             f"当前 {usage['no_hint']} 次"),
                _requirement("使用证据跨 ≥2 天", usage["days"] >= 2,
                             f"当前 {usage['days']} 天"),
                _requirement("拼写正确率 ≥80%", spelling["score"] >= 0.80,
                             f"当前 {spelling['pct']}%"),
                _requirement("听音辨词正确率 ≥70%", listening["score"] >= 0.70,
                             f"当前 {listening['pct']}%"),
                _requirement("语境理解正确率 ≥70%", reading["score"] >= 0.70,
                             f"当前 {reading['pct']}%"),
            ],
        },
    ]
    opened = 0
    for gate in gates:
        gate["met"] = all(item["met"] for item in gate["requirements"])
        if gate["met"] and opened == gate["level"] - 1:
            opened = gate["level"]
        else:
            gate["met"] = False
    return gates


def _all_in_one_day(rows) -> bool:
    days = {evidence_day(int(getattr(row, "created_at", 0) or 0)) for row in rows}
    days.discard("")
    return len(days) <= 1 and len(rows) >= 3


def summarize(rows, word_id: int | None = None, word_text: str = "", progress=None) -> dict:
    book = summarize_dimensions(rows)
    gates = level_gates(book)
    level = max((gate["level"] for gate in gates if gate["met"]), default=0)
    guard = {"false_mastery": False, "reason": ""}
    if level >= 2 and _all_in_one_day(rows):
        # Everything above Lv.1 is supposed to survive at least one night, so a single
        # marathon session is capped at 识记 even when every count lines up.
        level = 2
        guard = {"false_mastery": True,
                 "reason": "所有证据集中在同一天，掌握度暂封顶在「识记」，隔天复测才升级。"}
    next_gate = next((gate for gate in gates if gate["level"] == level + 1), None)
    return {
        "word_id": word_id,
        "word_text": word_text,
        "level": level,
        "level_code": LEVELS[level - 1][0] if level else "",
        "level_name": LEVELS[level - 1][1] if level else "未开始",
        "levels": [{"code": code, "name": name, "opened": index + 1 <= level}
                   for index, (code, name) in enumerate(LEVELS)],
        "dimensions": [book[key] for key in DIMENSION_KEYS],
        "next": None if next_gate is None else {
            "level": next_gate["level"],
            "code": next_gate["code"],
            "name": next_gate["name"],
            "requirements": next_gate["requirements"],
        },
        "guard": guard,
        "evidence_total": sum(stats["samples"] for stats in book.values()),
        "fsrs": None if progress is None else {
            "reps": int(getattr(progress, "reps", 0) or 0),
            "lapses": int(getattr(progress, "lapses", 0) or 0),
            "difficulty": round(float(getattr(progress, "difficulty", 0) or 0), 2),
            "stability": round(float(getattr(progress, "stability", 0) or 0), 2),
            "due_at": int(getattr(progress, "due_at", 0) or 0),
        },
    }
