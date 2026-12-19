"""Auditable WordFlow offline lesson batch staging; no production DB writes."""
import argparse
import json
import re
import os
import sqlite3
import time
import urllib.request
import urllib.error
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main"
STATE = ROOT / "outputs/scene-batch-work"
COST_INPUT = 2 / 1_000_000
COST_OUTPUT = 8 / 1_000_000
SYSTEM = """Create bilingual memory exercises for a Chinese college English-learning app.
Respond as JSON only: {"lessons":[{"target":"...", "phrase":"...", "meaning":"...", "scene":"...", "first":"...", "firstZh":"...", "second":"...", "secondZh":"...", "tip":"..."}]}.
For every English target: use a real natural collocation matching an attested sense from the supplied dictionary, or use the phrase itself for multi-word targets. Phrase must contain the target verbatim once. Each of two different, independent everyday or study contexts must contain that exact phrase once, including identical spelling. Give accurate natural simplified Chinese translations with a meaning consistent across both examples. Keep each sentence 7–24 words in natural English. Do not use a definition as an example, fake a word root or claim exam frequency. Avoid graphic, insulting or inappropriate contexts. Explain one concrete usage distinction in Chinese. Output all requested targets, once, without any others."""
FIELDS = ("target", "phrase", "meaning", "scene", "first", "firstZh", "second", "secondZh", "tip")


def norm(s):
    return re.sub(r"[.!?。！？]+$", "", " ".join(s.strip().lower().replace("’", "'").split())).strip()


def once(sentence, term):
    return len(re.findall(r"(?<![a-z'-])" + re.escape(term) + r"(?![a-z'-])", sentence, re.I | re.ASCII)) == 1


def load_inputs():
    words = {}
    for line in (ASSETS / "assets/lexicon/words.jsonl").read_text(encoding="utf-8").splitlines():
        word, rank, _, senses = json.loads(line)
        k = norm(word)
        if k in words:
            raise ValueError("Duplicate normalized dictionary key: " + k)
        words[k] = (rank, senses)
    known = set()
    for filename in ("memory_lessons", "learn_phrases"):
        for row in json.loads((ASSETS / f"res/raw/{filename}.json").read_text(encoding="utf-8")):
            known.update((norm(row["target"]), norm(row["phrase"])))
    return words, words.keys() & known


def validate(row, targets):
    if not isinstance(row, dict) or any(not isinstance(row.get(k), str) for k in FIELDS):
        return None, "missing field"
    clean = {k: " ".join(row[k].strip().replace("’", "'").split()) for k in FIELDS}
    if any(not v or len(v) > 300 for v in clean.values()):
        return None, "empty or oversized"
    target = clean["target"] = norm(clean["target"])
    phrase = clean["phrase"] = norm(clean["phrase"])
    if target not in targets or " " not in phrase or (" " in target and target != phrase) or not once(phrase, target):
        return None, "bad phrase"
    first, second = clean["first"], clean["second"]
    if norm(first) == norm(second) or not all(once(sentence, phrase) and once(sentence, target)
                                             for sentence in (first, second)):
        return None, "duplicates or invalid cloze"
    tokenize = lambda s: set(re.findall("[a-z]+", s.lower()))
    a, b = [tokenize(re.sub(re.escape(phrase), "", s, count=1, flags=re.I)) for s in (first, second)]
    if len(a) < 3 or len(b) < 3 or len(a & b) / len(a | b) > 0.72:
        return None, "near-identical or empty context"
    if any(not re.search(r"[\u3400-\u9fff]", clean[k]) for k in ("meaning", "scene", "firstZh", "secondZh", "tip")):
        return None, "missing Chinese"
    if clean["firstZh"] == clean["secondZh"]:
        return None, "repeated translation"
    clean["source"] = "generated_pack"
    return clean, None


def connect():
    STATE.mkdir(exist_ok=True)
    db = sqlite3.connect(STATE / "progress.db")
    db.executescript("""
        CREATE TABLE IF NOT EXISTS lessons(word TEXT PRIMARY KEY, body TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS requests(
          id INTEGER PRIMARY KEY, count INTEGER NOT NULL,
          reserved REAL NOT NULL, charged REAL, result TEXT NOT NULL);
    """)
    return db


def request(rows, db, key, budget):
    data = {
        "model": "deepseek-flash", "thinking": {"type": "disabled"},
        "response_format": {"type": "json_object"}, "max_tokens": 7000,
        "messages": [
            {"role": "system", "content": SYSTEM},
            {"role": "user", "content": json.dumps(rows, ensure_ascii=False, separators=(",", ":"))}
        ]
    }
    body = json.dumps(data, ensure_ascii=False).encode("utf-8")
    # Charge unknown and interrupted requests at their reserved upper estimate on resume.
    upper = (len(body) + 1000) * COST_INPUT + data["max_tokens"] * COST_OUTPUT
    with db:
        db.execute("BEGIN IMMEDIATE")
        spent = db.execute("SELECT COALESCE(SUM(COALESCE(charged,reserved)),0) FROM requests").fetchone()[0]
        if spent + upper > budget:
            return False
        rid = db.execute("INSERT INTO requests(count,reserved,result) VALUES(?,?,'pending')",
                         (len(rows), upper)).lastrowid
    req = urllib.request.Request("https://api.deepseek.com/chat/completions", data=body,
                                 headers={"Authorization": "Bearer " + key, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=140) as res:
            payload = json.load(res)
        usage = payload.get("usage") or {}
        cost = (int(usage["prompt_tokens"]) * COST_INPUT + int(usage["completion_tokens"]) * COST_OUTPUT
                if "prompt_tokens" in usage and "completion_tokens" in usage else upper)
        choice, = payload["choices"]
        if choice["finish_reason"] != "stop":
            raise ValueError("truncated")
        lessons = json.loads(choice["message"]["content"])["lessons"]
        if not isinstance(lessons, list):
            raise ValueError("not a lesson list")
    except (urllib.error.URLError, TimeoutError, ValueError, KeyError, TypeError):
        with db:
            db.execute("UPDATE requests SET result='stopped on provider or response error' WHERE id=?", (rid,))
        raise SystemExit("Provider or response error; stopped. Inspect configuration before resuming.")
    targets = {r[0] for r in rows}
    total = 0
    with db:
        for item in lessons:
            item, issue = validate(item, targets)
            if not issue:
                cursor = db.execute("INSERT OR IGNORE INTO lessons VALUES(?,?)",
                                    (item["target"], json.dumps(item, ensure_ascii=False)))
                total += cursor.rowcount
        db.execute("UPDATE requests SET charged=?,result=? WHERE id=?", (cost, f"accepted {total}", rid))
    print(f"Request {rid}: accepted {total}/{len(rows)}; upper estimate charged CNY {cost:.4f}", flush=True)
    return True


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--run", action="store_true")
    p.add_argument("--budget-cny", type=float, default=0)
    p.add_argument("--max-requests", type=int, default=1)
    p.add_argument("--batch-size", type=int, default=20)
    p.add_argument("--export-candidate", action="store_true")
    args = p.parse_args()
    assert 1 <= args.batch_size <= 20
    words, known = load_inputs()
    with connect() as db:
        accepted = {r[0]: r[1] for r in db.execute("SELECT word,body FROM lessons")}
        missing = sorted(words.keys() - known - accepted.keys(), key=lambda word: (words[word][0] or 9999999, word))
        print(f"Vocabulary {len(words)}; original coverage {len(known)}; valid candidates {len(accepted)}; missing {len(missing)}")
        if args.export_candidate:
            if missing or any(validate(json.loads(body), words.keys())[1] for body in accepted.values()):
                raise SystemExit("Incomplete or invalid: export refused.")
            out = STATE / "full-candidate.json"
            out.write_text(json.dumps([json.loads(accepted[k]) for k in sorted(accepted)],
                                      ensure_ascii=False, indent=2), encoding="utf-8")
            print("Candidate exported; semantic review and Android regression still required.")
        if not args.run:
            return
        from math import isfinite
        if not isfinite(args.budget_cny) or args.budget_cny <= 0 or args.max_requests < 1:
            raise SystemExit("An explicit positive authorized budget and request limit are required.")
        key = os.environ.get("DEEPSEEK_API_KEY")
        if not key:
            raise SystemExit("No DeepSeek credential available in the execution environment.")
        for offset in range(0, min(len(missing), args.batch_size * args.max_requests), args.batch_size):
            rows = [[w, words[w][1]] for w in missing[offset:offset+args.batch_size]]
            if not request(rows, db, key, args.budget_cny):
                print("Stopped before exceeding the authorized estimated spend cap.")
                return
            time.sleep(0.2)


if __name__ == "__main__":
    main()
