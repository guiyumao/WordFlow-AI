"""Immersive scenario challenges: put today's words into a room and make the learner talk.

Design constraints that matter more than the pretty picture:

* No LLM is required. Every reply is composed from the scenario template, so the
  challenge still runs on a phone with no network and costs nothing per turn.
* The grader is transparent: target-word coverage, a handful of grammar checks that are
  actually decidable without a parser, and a naturalness score built from those. It never
  invents a correction it cannot justify.
* A word only earns "usage" evidence when it is said inside a sentence, not when it is
  merely present in the text.
"""

import re

SCENARIOS: dict[str, dict] = {
    "hotel": {
        "title": "纽约酒店 · 入住挑战",
        "place": "酒店大堂前台",
        "place_en": "hotel front desk",
        "role": "酒店前台工作人员",
        "props": "🏨",
        "opening": "Good evening! Welcome to the Hudson Hotel. How can I help you tonight?",
        "goals": [
            ("确认你有一笔酒店预订",
             "Try: I have a reservation under the name …"),
            ("确认今晚还有可入住的房间",
             "Try: Is a quiet room available for tonight?"),
            ("确认入住时间，或说明要取消",
             "Try: I'd like to confirm my check-in time."),
        ],
        "polite": True,
    },
    "airport": {
        "title": "机场登机 · 行李丢失",
        "place": "登机口服务台",
        "place_en": "boarding desk",
        "role": "航空公司地勤",
        "props": "✈️",
        "opening": "Good morning. This is the boarding desk. What can I do for you?",
        "goals": [
            ("说明你的航班与登机时间",
             "Try: My flight departs at …, is the gate boarding?"),
            ("报告行李没有到达",
             "Try: My luggage hasn't arrived. Could you check it?"),
            ("要求改签或索要延误证明",
             "Try: Could you rebook me on the next flight?"),
        ],
        "polite": True,
    },
    "cafe": {
        "title": "街角咖啡店 · 点单",
        "place": "柜台",
        "place_en": "counter",
        "role": "咖啡师",
        "props": "☕",
        "opening": "Hi there! What can I get started for you today?",
        "goals": [
            ("点一杯饮品并说明大小",
             "Try: I'd like a medium latte, please."),
            ("询问是否有你想要的配料",
             "Try: Do you have any oat milk available?"),
            ("确认价格并付款",
             "Try: Could I confirm the total?"),
        ],
        "polite": True,
    },
    "interview": {
        "title": "英语求职面试 · 一面",
        "place": "面试间",
        "place_en": "interview room",
        "role": "HR 面试官",
        "props": "💼",
        "opening": "Thanks for coming in. Tell me a little about yourself.",
        "goals": [
            ("介绍你的专业背景",
             "Try: I major in …, and I'm responsible for …"),
            ("举例说明你解决过的问题",
             "Try: Once I handled … by …"),
            ("询问岗位要求或后续流程",
             "Try: Could you tell me what the next step is?"),
        ],
        "polite": True,
    },
    "hospital": {
        "title": "国外医院 · 就诊",
        "place": "门诊分诊台",
        "place_en": "triage desk",
        "role": "分诊护士",
        "props": "🏥",
        "opening": "Good afternoon. Please tell me what brings you in today.",
        "goals": [
            ("说明你的症状与持续时间",
             "Try: I've had a sore throat for three days."),
            ("说明过敏史或正在服用的药",
             "Try: I'm allergic to …"),
            ("确认下一步检查或取药方式",
             "Try: Do I need any further tests?"),
        ],
        "polite": True,
    },
}

SCENARIO_HINTS = {
    "hotel": ("reservation", "room", "check", "stay", "book", "cancel", "confirm",
              "available", "suite", "lobby", "reception"),
    "airport": ("flight", "boarding", "luggage", "baggage", "passport", "delay",
                "gate", "depart", "ticket", "customs"),
    "cafe": ("coffee", "menu", "order", "cup", "milk", "sugar", "bill", "drink",
             "snack", "tea"),
    "interview": ("interview", "resume", "salary", "colleague", "experience",
                  "position", "company", "career", "team", "skill"),
    "hospital": ("doctor", "pain", "symptom", "medicine", "nurse", "fever",
                 "allergy", "hurt", "hospital", "prescription"),
}

POLITE_MARKERS = ("please", "could", "would", "may i", "thank", "sorry", "excuse me")
IRREGULAR_VERBS = {
    "begin": ("began", "begun"), "buy": ("bought",), "catch": ("caught",),
    "choose": ("chose", "chosen"), "come": ("came",), "do": ("did", "done"),
    "eat": ("ate", "eaten"), "feel": ("felt",), "find": ("found",),
    "get": ("got", "gotten"), "give": ("gave", "given"), "go": ("went", "gone"),
    "have": ("had",), "hear": ("heard",), "keep": ("kept",), "know": ("knew", "known"),
    "leave": ("left",), "lose": ("lost",), "make": ("made",), "meet": ("met",),
    "pay": ("paid",), "say": ("said",), "see": ("saw", "seen"), "send": ("sent",),
    "speak": ("spoke", "spoken"), "take": ("took", "taken"), "tell": ("told",),
    "think": ("thought",), "write": ("wrote", "written"),
}


def pick_scenario(target_words, requested: str = "") -> str:
    if requested in SCENARIOS:
        return requested
    lowered = [word.lower() for word in target_words]
    best, best_hits = "hotel", 0
    for name, hints in SCENARIO_HINTS.items():
        hits = sum(1 for word in lowered if word in hints)
        if hits > best_hits:
            best, best_hits = name, hits
    return best


def _variants(word: str) -> set[str]:
    base = word.lower().strip()
    forms = {base, base + "s", base + "es", base + "ed", base + "ing", base + "d"}
    if base.endswith("e"):
        forms |= {base[:-1] + "ing", base[:-1] + "ed"}
    if base.endswith("y"):
        forms |= {base[:-1] + "ies", base[:-1] + "ied"}
    if len(base) >= 3 and base[-1] not in "aeiou" and base[-2] in "aeiou":
        forms |= {base + base[-1] + "ed", base + base[-1] + "ing"}
    forms |= set(IRREGULAR_VERBS.get(base, ()))
    return forms


def build_challenge(target_words, scenario: str = "", cefr: str = "B1") -> dict:
    """Spread the target words across the scenario's three tasks, round-robin."""
    words = []
    for word in target_words:
        cleaned = (word or "").strip().lower()
        if cleaned and cleaned not in words:
            words.append(cleaned)
    words = words[:6]
    key = pick_scenario(words, scenario)
    template = SCENARIOS[key]
    tasks = []
    for index, (goal, hint) in enumerate(template["goals"]):
        tasks.append({
            "index": index + 1,
            "goal": goal,
            "hint": hint,
            "words": words[index::len(template["goals"])],
        })
    if words and not tasks[0]["words"]:
        # Fewer words than tasks: the first task must still carry the whole point of the
        # exercise, otherwise the learner can finish it without saying a target word.
        tasks[0]["words"] = words[:1]
    return {
        "scenario": key,
        "title": template["title"],
        "place": template["place"],
        "place_en": template["place_en"],
        "role": template["role"],
        "props": template["props"],
        "opening": template["opening"],
        "cefr_level": cefr,
        "target_words": words,
        "tasks": tasks,
        "hints": [task["hint"] for task in tasks],
        "polite": template["polite"],
    }


def _tokens(text: str) -> list[str]:
    return re.findall(r"[a-zA-Z']+", text or "")


def target_usage(target_words, text: str) -> tuple[list[str], list[str]]:
    tokens = {token.lower().strip("'") for token in _tokens(text)}
    used, missing = [], []
    for word in target_words:
        if _variants(word) & tokens:
            used.append(word)
        else:
            missing.append(word)
    return used, missing


def grammar_checks(text: str) -> list[dict]:
    problems = []
    if not text or not text.strip():
        return [{"code": "empty", "message": "没有听到内容，按住麦克风再说一次。",
                 "suggest": ""}]
    raw = text.strip()
    if raw[0].isalpha() and raw[0].islower():
        problems.append({"code": "capital", "message": "句首要大写。",
                         "suggest": raw[0].upper() + raw[1:]})
    lowered = " " + raw.lower() + " "
    vowel_article = re.search(r"\ba\s+([aeiou][a-z]+)", lowered)
    if vowel_article:
        word = vowel_article.group(1)
        problems.append({"code": "article",
                         "message": f"元音开头的 {word} 前面要用 an，不是 a。",
                         "suggest": f"an {word}"})
    consonant_article = re.search(r"\ban\s+([bcdfgjklmnpqrstvwxyz][a-z]+)", lowered)
    if consonant_article:
        word = consonant_article.group(1)
        problems.append({"code": "article",
                         "message": f"{word} 以辅音开头，前面用 a。",
                         "suggest": f"a {word}"})
    if "  " in raw:
        problems.append({"code": "spacing", "message": "句子中间有连续空格。", "suggest": ""})
    if re.search(r"\bi\s+am\s+agree\b", lowered):
        problems.append({"code": "verb-form", "message": "agree 本身就是动词，用 I agree。",
                         "suggest": "I agree with …"})
    if re.search(r"\bhe\s+go\b|\bshe\s+go\b|\bit\s+go\b", lowered):
        problems.append({"code": "third-person", "message": "第三人称单数动词要加 s。",
                         "suggest": "he goes"})
    if re.search(r"\b(didn't|did not)\s+\w+ed\b", lowered):
        problems.append({"code": "past-double", "message": "didn't 后面用动词原形。",
                         "suggest": "didn't go"})
    return problems


def _naturalness(text: str, problems, polite: bool) -> int:
    score = 62
    words = _tokens(text)
    if len(words) >= 6:
        score += 8
    if len(words) >= 10:
        score += 4
    if text.strip().endswith((".", "?", "!")):
        score += 4
    lowered = text.lower()
    if any(marker in lowered for marker in POLITE_MARKERS):
        score += 8
    elif polite:
        score -= 6
    score -= 7 * len([item for item in problems if item["code"] != "capital"])
    return max(25, min(100, score))


def _sentence_defects(text: str) -> list[dict]:
    """Reject input that only *contains* a word without being a sentence.

    ``bank bank bank bank`` and ``reservation confirm hotel`` both used to earn usage
    evidence, which turned the score into a count of attempts rather than a measure of
    whether the learner can actually use the word. These checks are deliberately narrow
    and explainable; they never claim to judge meaning.
    """
    defects = []
    tokens = [token.lower().strip("'") for token in _tokens(text)]
    if len(tokens) < 4:
        defects.append({"code": "not-a-sentence",
                        "message": "这还不算一句话：至少要说 4 个词，包含主语和动词。",
                        "suggest": "I would like to pay by card, please."})
        return defects
    counts: dict[str, int] = {}
    for token in tokens:
        counts[token] = counts.get(token, 0) + 1
    top = max(counts.values())
    if top >= 3:
        worst = max(counts, key=lambda key: counts[key])
        defects.append({"code": "repetition",
                        "message": f"“{worst}”重复了 {top} 次，这不像一句话。",
                        "suggest": "把目标词放进一句完整的话里。"})
    elif len(set(tokens)) / len(tokens) < 0.5:
        defects.append({"code": "repetition",
                        "message": "句子里的词重复太多，这不像一句话。",
                        "suggest": "换一句自然的话再说一次。"})
    return defects


def used_hint(text: str, hints) -> bool:
    """True when the answer is mostly a copy of the hint we just showed."""
    answer = {token.lower().strip("'") for token in _tokens(text)}
    if not answer:
        return False
    for hint in hints or ():
        source = {token.lower().strip("'") for token in _tokens(hint or "")}
        source -= {"try", "i", "a", "the", "to", "my", "is", "it", "and", "of"}
        if not source:
            continue
        overlap = len(answer & source) / len(source)
        if overlap >= 0.8:
            return True
    return False


def evaluate_turn(challenge: dict, text: str, already_used=()) -> dict:
    targets = list(challenge.get("target_words", []))
    terms = list(challenge.get("task_terms") or ())
    defects = _sentence_defects(text)
    if defects:
        # The word may appear, but nothing usable was said: never credit it.
        present, _ = target_usage(targets, text)
        return {
            "used_now": [],
            "used_total": [word for word in targets if word in already_used],
            "missing": [word for word in targets if word not in already_used],
            "problems": defects,
            "critical": defects,
            "rejected": present,
            "score": 30,
            "completed": False,
            "task_met": False,
            "reply": "I need a full sentence, please — at least four words, "
                     "with the word inside it.",
            "next_word": next((word for word in targets if word not in already_used), ""),
            "hint_used": False,
        }
    used_now, missing = target_usage(targets, text)
    total_used = []
    for word in targets:
        if word in already_used or word in used_now:
            total_used.append(word)
    problems = grammar_checks(text)
    polite = bool(challenge.get("polite"))
    score = _naturalness(text, problems, polite)
    hint_used = used_hint(text, challenge.get("hints"))
    # 三件事分开判：词用上了、话是完整句、任务真的办成了。
    # 只说 “I want to go to the bank.” 也能把目标词说完，但它没有确认任何预订，
    # 之前这类回答被判成 completed=True，等于给「运用」开了后门。
    task_met = _task_met(text, terms, targets)
    completed = bool(targets) and len(total_used) == len(targets) and task_met
    next_words = [word for word in targets if word not in total_used]
    if target_usage(targets, text)[0]:
        praise = "Nice, you used “" + "”, “".join(used_now) + "”. "
    else:
        praise = ""
    critical = [item for item in problems if item["code"] not in ("capital", "spacing")]
    if completed:
        reply = ("That's everything I need — the "
                 + challenge.get("place_en", "front desk") + " is sorted. Well done!")
    elif not next_words and not task_met:
        reply = ("You used the words, but I still don't know what you need. "
                 "Say your actual request in one sentence.")
    elif next_words:
        reply = (praise if praise else "Thanks. ") + \
                f"Now, could you say something using “{next_words[0]}”?"
    else:
        reply = "Thanks. Let me check that for you."
    return {
        "used_now": used_now,
        "used_total": total_used,
        "missing": missing,
        "problems": problems,
        "critical": critical,
        "rejected": [],
        "score": score,
        "completed": completed,
        "task_met": task_met,
        "reply": reply,
        "next_word": next_words[0] if next_words else "",
        "hint_used": hint_used,
    }


def task_terms(scenario: str) -> list[str]:
    """Words that make the task itself count, not just the target vocabulary."""
    return list(SCENARIO_HINTS.get(scenario, ()))


_INTENT = re.compile(
    r"\b(could|would|can|may|shall|should|please|help|need|want|like|wish|"
    r"looking for|here to|here for|check in|booked|booking)\b")
_FILLER = {"i", "you", "we", "my", "our", "a", "an", "the", "to", "for", "of", "is",
           "it", "and", "in", "on", "at", "with", "this", "that", "am", "are", "do",
           "does", "have", "has", "be", "here", "now", "tonight", "please", "thanks"}


def _task_met(text: str, terms, targets=()) -> bool:
    """The task counts only when the learner actually asks for something.

    Matching a keyword is not enough: "I bank confirm hotel" hits every target word and
    the word *hotel*, yet nobody at the front desk learns what the guest wants. So the
    sentence must also carry a request/intent marker and some content beyond the drill
    words themselves.
    """
    if not terms:
        # Callers that build a challenge without task words (unit tests, ad-hoc drills)
        # keep the old contract: word coverage alone finishes the scene.
        return True
    low = text.lower()
    hit = next((term for term in terms
                if re.search(r"\b" + re.escape(term) + r"\w*\b", low)), "")
    if not hit:
        return False
    if not ("?" in text or _INTENT.search(low)):
        return False
    drill = {word.lower() for word in targets}
    extra = {token.lower() for token in _tokens(text)} - drill - _FILLER
    return len(extra) >= 2

