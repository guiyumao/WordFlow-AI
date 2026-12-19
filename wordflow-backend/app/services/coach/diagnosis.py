"""Per-word diagnosis: why a specific word refuses to stick.

The app already has an aggregate diagnosis screen. That one answers "what is wrong with
my study habits". This module answers the question a learner actually asks:

    "为什么就这个 abandon 我背了十二遍还是记不住？"

Every finding carries the raw counts it was derived from, a concrete drill, and the way
the app will change its teaching for this word. No finding is produced without samples:
"no evidence" is reported as no evidence, never as a guess.
"""

from difflib import SequenceMatcher

from app.services.coach.mastery import LEVELS, looks_alike, sounds_alike, summarize

DRILLS = {
    "spell-double": {
        "id": "spell-double",
        "title": "分音节拼写（重点写双写字母）",
        "steps": [
            "把单词按音节写在纸上：a-ban-don，读出每一节",
            "只遮住双写的那一段，抄写三遍，每遍读完再写",
            "隔 10 分钟默写一次，错在哪一节就在那一节下面画线",
        ],
        "minutes": 4,
    },
    "spell-shape": {
        "id": "spell-shape",
        "title": "拼写形状训练",
        "steps": [
            "先看整词轮廓（长词、短词、有几个音节）再落笔",
            "把词拆成 2–3 段，每段只写一次，全部写完再核对",
            "用「听写 → 核对 → 重写错段」循环两轮",
        ],
        "minutes": 5,
    },
    "listen-pair": {
        "id": "listen-pair",
        "title": "最小对立听辨",
        "steps": [
            "把易混的两词并排朗读，只注意第一个音节的差别",
            "闭眼听 6 个词，判断听到的是哪一个，记录错的位置",
            "再用这个词自己造一句，说出来让耳朵确认",
        ],
        "minutes": 5,
    },
    "semantic-contrast": {
        "id": "semantic-contrast",
        "title": "近形近义对比",
        "steps": [
            "两张图并排：一个词一张，图下写一句话区分",
            "用「不是 A，而是 B」的句式各说一句",
            "做 4 道二选一，错的那道当场把区别写下来",
        ],
        "minutes": 6,
    },
    "recall-no-hint": {
        "id": "recall-no-hint",
        "title": "无提示主动回忆",
        "steps": [
            "只看中文释义，先在心里拼出整个单词再翻面",
            "翻面前不许看首字母、不许看长度提示",
            "连续两轮都独立正确才算通过",
        ],
        "minutes": 4,
    },
    "usage-scene": {
        "id": "usage-scene",
        "title": "场景造句运用",
        "steps": [
            "选一个生活场景（点餐、问路、面试）",
            "用这个词说一句完整的话，必须带主语和动词",
            "把句子说给 AI 场景挑战，看它是否判定用对",
        ],
        "minutes": 5,
    },
    "read-context": {
        "id": "read-context",
        "title": "语境理解训练",
        "steps": [
            "读一句挖掉目标词的句子，从四个释义里选出最合适的一个",
            "选错就回到原句，把上下文线索（搭配、语气、对象）划出来",
            "连续两句都选对，再换一个新句子复测",
        ],
        "minutes": 5,
    },
    "listen-dictate": {
        "id": "listen-dictate",
        "title": "听音拼写",
        "steps": [
            "只听发音不看拼写，先写完整单词",
            "写错就回放慢速一遍，只改错的音节",
            "隔 10 分钟再听写一次，确认不是靠刚才的记忆",
        ],
        "minutes": 4,
    },
    "memory-anchor": {
        "id": "memory-anchor",
        "title": "换一个记忆锚点",
        "steps": [
            "换一张配图：当前这张和词义对不上就换",
            "给这个词找一个中文谐音或画面，写进备注",
            "间隔从今天改成 1 天后、3 天后两档复测",
        ],
        "minutes": 3,
    },
}

SEVERITY_ORDER = {"high": 0, "medium": 1, "low": 2, "info": 3}


def _value(row, name, default=None):
    if hasattr(row, name):
        return getattr(row, name)
    return row.get(name, default)


def _collapse_doubles(text: str) -> str:
    collapsed = []
    for character in text:
        if not collapsed or collapsed[-1] != character:
            collapsed.append(character)
    return "".join(collapsed)


def _missing_double(word: str, answer: str) -> str:
    """Which doubled letter was typed only once. Empty when that is not the mistake."""
    if not word or not answer:
        return ""
    if _collapse_doubles(answer) != _collapse_doubles(word):
        return ""
    for index in range(len(word) - 1):
        if word[index] == word[index + 1]:
            letter = word[index]
            if answer.count(letter) < word.count(letter):
                return letter
    return ""


def _finding(code, dimension, severity, headline, because, drill, evidence=None):
    return {
        "code": code,
        "dimension": dimension,
        "severity": severity,
        "headline": headline,
        "because": because,
        "drill": DRILLS[drill],
        "evidence": evidence or {},
    }


def diagnose(rows, word_text: str, word_id: int | None = None, progress=None,
             known_words=()) -> dict:
    book = summarize(rows, word_id, word_text, progress)
    by_dimension = {stats["id"]: stats for stats in book["dimensions"]}
    findings: list[dict] = []
    word = (word_text or "").strip().lower()

    if not rows:
        findings.append(_finding(
            "no-evidence", "recognition", "info",
            "这个词还没有可分析的记录",
            "没有任何分维度证据，先完成一轮识记和拼写再来诊断。",
            "recall-no-hint"))

    # ---------------------------------------------------------------- spelling
    spelling_rows = [row for row in rows if _value(row, "dimension") == "spelling"]
    dropped = [(row, _missing_double(word, (_value(row, "answered_text", "") or "").lower()))
               for row in spelling_rows if not bool(_value(row, "outcome", False))]
    dropped = [(row, letter) for row, letter in dropped if letter]
    if len(dropped) >= 2:
        letter = dropped[0][1]
        findings.append(_finding(
            "spelling-dropped-double", "spelling", "high",
            f"拼写时容易漏掉第二个「{letter}」",
            f"{len(spelling_rows)} 次拼写中有 {len(dropped)} 次只写了一个「{letter}」，"
            f"其余位置都对，说明不是不认识，是双写没形成肌肉记忆。",
            "spell-double",
            {"word": word, "letter": letter, "misses": len(dropped),
             "samples": len(spelling_rows)}))

    if by_dimension["spelling"]["samples"] >= 3 and by_dimension["spelling"]["score"] < 0.5:
        findings.append(_finding(
            "spelling-shaky", "spelling", "high",
            "拼写的整体形状记不牢",
            f"拼写 {by_dimension['spelling']['samples']} 次，正确率仅 "
            f"{by_dimension['spelling']['pct']}%，错误位置分散，不是单点漏写。",
            "spell-shape",
            {"samples": by_dimension["spelling"]["samples"],
             "pct": by_dimension["spelling"]["pct"]}))

    spelling_wrong = [row for row in spelling_rows if not bool(_value(row, "outcome", False))]
    if (len(spelling_wrong) >= 1 and by_dimension["spelling"]["samples"] >= 3
            and by_dimension["spelling"]["score"] < 0.7
            and not any(finding["code"] in ("spelling-shaky", "spelling-dropped-double")
                        for finding in findings)):
        # Misspellings that are neither a dropped doubled letter nor a wholesale collapse
        # still deserve a verdict: staying silent here is how a learner concludes the app
        # has nothing to say about the word they keep getting wrong.
        findings.append(_finding(
            "spelling-unstable", "spelling", "medium",
            "拼写还没稳定下来",
            f"拼写 {by_dimension['spelling']['samples']} 次里有 {len(spelling_wrong)} 次出错，"
            "但每次错的位置不固定，说明整体拼写形状还没有定型。",
            "spell-shape",
            {"samples": by_dimension["spelling"]["samples"], "wrong": len(spelling_wrong)}))

    # ---------------------------------------------------------------- listening
    listening_rows = [row for row in rows if _value(row, "dimension") == "listening"]
    listened_wrong = [(_value(row, "answered_text", "") or "").lower() for row in listening_rows
                      if not bool(_value(row, "outcome", False))]
    soundalikes = [answer for answer in listened_wrong if sounds_alike(word, answer)]
    if len(soundalikes) >= 2:
        partner = max(set(soundalikes), key=soundalikes.count)
        findings.append(_finding(
            "listening-soundalike", "listening", "high",
            f"听音时会把 {word} 听成 {partner}",
            f"{len(listening_rows)} 次听辨里有 {len(soundalikes)} 次写成了读音相同的 "
            f"{partner}，说明两词的音形还没分开。",
            "listen-pair",
            {"word": word, "confused_with": partner, "times": len(soundalikes)}))

    # -------------------------------------------------------------- recognition
    recognition_rows = [row for row in rows if _value(row, "dimension") == "recognition"]
    wrong_answers = [(_value(row, "answered_text", "") or "").strip().lower()
                     for row in recognition_rows if not bool(_value(row, "outcome", False))]
    known = {item.strip().lower() for item in known_words if item and item.strip()}
    twins = [answer for answer in wrong_answers
             if answer and (answer in known or looks_alike(word, answer)) and answer != word]
    if len(twins) >= 2:
        partner = max(set(twins), key=twins.count)
        findings.append(_finding(
            "semantic-confusion", "recognition", "high",
            f"经常与 {partner} 混淆",
            f"{len(recognition_rows)} 次识别里有 {len(twins)} 次答成 {partner}，"
            f"两词拼写相似度 {SequenceMatcher(None, word, partner).ratio():.2f}。",
            "semantic-contrast",
            {"word": word, "confused_with": partner, "times": len(twins)}))

    # ------------------------------------------------------------ meta patterns
    hint_heavy = [stats for stats in by_dimension.values()
                  if stats["samples"] >= 3 and stats["hint_rate"] >= 0.5]
    if hint_heavy:
        worst = max(hint_heavy, key=lambda stats: stats["hint_rate"])
        findings.append(_finding(
            "hint-dependency", worst["id"], "medium",
            f"「{worst['label']}」有一半以上靠提示才对",
            f"{worst['samples']} 次里 {round(worst['hint_rate'] * 100)}% 用了提示，"
            "提示下的正确不算真的会。",
            "recall-no-hint",
            {"dimension": worst["id"], "hint_rate": worst["hint_rate"]}))

    if progress is not None:
        lapses = int(getattr(progress, "lapses", 0) or 0)
        stability = float(getattr(progress, "stability", 0) or 0)
        if lapses >= 2 and stability < 3.0:
            findings.append(_finding(
                "short-term-forgetting", "recognition", "high",
                "记得住一会儿，隔天就忘",
                f"已遗忘 {lapses} 次，记忆稳定性只有 {stability:.1f} 天，"
                "说明记忆锚点本身不成立，继续加遍数会越练越烦。",
                "memory-anchor",
                {"lapses": lapses, "stability": round(stability, 2)}))

    if by_dimension["recognition"]["score"] >= 0.7 and by_dimension["usage"]["samples"] == 0:
        findings.append(_finding(
            "usage-avoidance", "usage", "medium",
            "认识，但从来没用过",
            f"词义识别已到 {by_dimension['recognition']['pct']}%，场景运用 0 次，"
            "被动词汇和主动词汇之间还差一步。",
            "usage-scene",
            {"recognition_pct": by_dimension["recognition"]["pct"]}))

    if (by_dimension["recognition"]["score"] >= 0.7
            and by_dimension["listening"]["samples"] >= 2
            and by_dimension["listening"]["score"] < 0.5):
        findings.append(_finding(
            "listening-gap", "listening", "medium",
            "看得懂，但听不出来",
            f"词义识别 {by_dimension['recognition']['pct']}%，听辨只有 "
            f"{by_dimension['listening']['pct']}%，阅读和听力的词形没有连起来。",
            "listen-pair",
            {"recognition_pct": by_dimension["recognition"]["pct"],
             "listening_pct": by_dimension["listening"]["pct"]}))

    if (by_dimension["reading"]["samples"] >= 2
            and by_dimension["reading"]["score"] < 0.5
            and by_dimension["recognition"]["score"] >= 0.6):
        findings.append(_finding(
            "reading-gap", "reading", "medium",
            "认得这个词，放进句子里就选错",
            f"词义识别 {by_dimension['recognition']['pct']}%，语境理解只有 "
            f"{by_dimension['reading']['pct']}%，说明记的是中文释义而不是用法。",
            "read-context",
            {"reading_pct": by_dimension["reading"]["pct"],
             "samples": by_dimension["reading"]["samples"]}))

    guard = book.get("guard") or {}
    if guard.get("false_mastery") and book["level"] >= 2:
        findings.append(_finding(
            "single-day-peak", "recognition", "high",
            "证据都在同一天，等级不再往上走",
            guard.get("reason") or "所有证据集中在同一天，隔天复测才升级。",
            "recall-no-hint",
            {"evidence_total": book["evidence_total"],
             "days": max((stats["days"] for stats in by_dimension.values()), default=0)}))

    findings.sort(key=lambda item: SEVERITY_ORDER.get(item["severity"], 9))
    weakest = min((stats for stats in by_dimension.values() if stats["samples"]),
                  key=lambda stats: stats["score"], default=None)
    return {
        "word_id": word_id,
        "word_text": word_text,
        "level": book["level"],
        "level_code": book["level_code"],
        "level_name": book["level_name"],
        "dimensions": book["dimensions"],
        "weakest": None if weakest is None else {
            "id": weakest["id"], "label": weakest["label"], "pct": weakest["pct"]},
        "findings": findings,
        "next": book["next"],
        "guard": book["guard"],
        "plan": [{"step": index + 1, "drill": finding["drill"]["title"],
                  "minutes": finding["drill"]["minutes"]}
                 for index, finding in enumerate(findings[:3])],
        "evidence_total": book["evidence_total"],
    }


def find_confusables(words, limit: int = 10) -> list[dict]:
    """Personal look-alike / sound-alike pairs from the words the learner actually knows."""
    cleaned = sorted({word.strip().lower() for word in words if word and word.strip().isalpha()})
    pairs = []
    for index, left in enumerate(cleaned):
        for right in cleaned[index + 1:]:
            if abs(len(left) - len(right)) > 4:
                continue
            same_sound = sounds_alike(left, right)
            ratio = SequenceMatcher(None, left, right).ratio()
            if not (same_sound or (ratio >= 0.72 and left[0] == right[0])):
                continue
            pairs.append({
                "a": left,
                "b": right,
                "reason": "读音相同" if same_sound else "拼写相近",
                "spelling": round(ratio, 2),
                "focus": ("先分清第一个元音的发音，再记两词各自搭配"
                          if same_sound else "只记不同的那几个字母，其余当作同一骨架"),
                "score": round(ratio + (0.2 if same_sound else 0), 2),
            })
    pairs.sort(key=lambda pair: pair["score"], reverse=True)
    return pairs[:limit]


def confusion_from_evidence(rows, word_text: str) -> list[str]:
    """Words the learner literally typed instead of the head word."""
    word = (word_text or "").strip().lower()
    seen = []
    for row in rows:
        answer = (_value(row, "answered_text", "") or "").strip().lower()
        if answer and answer != word and answer.replace(" ", "").isalpha() and len(answer) <= 24:
            if sounds_alike(word, answer) or looks_alike(word, answer):
                if answer not in seen:
                    seen.append(answer)
    return seen[:5]


def level_name(code: str) -> str:
    for level_code, name in LEVELS:
        if level_code == code:
            return name
    return "未开始"
