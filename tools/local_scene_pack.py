"""Generate WordFlow lesson candidates via an explicitly local llama-server."""
import argparse
import json
import time
import urllib.request
import urllib.error
from pathlib import Path
from stage_scene_pack import SYSTEM, FIELDS, STATE, connect, load_inputs, validate

PORT = 18347
API = f"http://127.0.0.1:{PORT}/v1/chat/completions"
OPEN = urllib.request.build_opener(urllib.request.ProxyHandler({}))
SCHEMA = {"type": "object", "properties": {"lessons": {"type": "array", "items": {
    "type": "object", "properties": {k: {"type": "string"} for k in FIELDS},
    "required": list(FIELDS), "additionalProperties": False
}}}, "required": ["lessons"], "additionalProperties": False}
PILOT = ("university", "abbreviation", "reschedule", "besides", "accommodation", "bicycle",
         "threshold", "sufficient", "withstand", "fruit", "thus", "garment")


def call(rows, attempt):
    max_out = 1200 + len(rows) * 250
    content = json.dumps(rows, ensure_ascii=False, separators=(",", ":"))
    if attempt:
        content += "\nUse the exact uninflected target spelling for the cloze. Only output real natural phrases and two different situations."
    data = {"model": "wordflow-local", "temperature": 0.28 + 0.12 * min(attempt, 3),
            "seed": 2861 + attempt, "stream": False, "max_tokens": max_out,
            "response_format": {"type": "json_object", "schema": SCHEMA},
            "messages": [{"role": "system", "content": SYSTEM},
                         {"role": "user", "content": content}]}
    req = urllib.request.Request(API, json.dumps(data, ensure_ascii=False).encode(),
                                 {"Content-Type": "application/json"})
    with OPEN.open(req, timeout=260) as response:
        payload = json.load(response)
    return json.loads(payload["choices"][0]["message"]["content"])["lessons"], payload.get("timings", {})


def atomic_json(path, payload):
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
    temp.replace(path)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--pilot", action="store_true")
    p.add_argument("--batch-size", type=int, default=5, choices=range(1,9))
    p.add_argument("--rounds", type=int, default=4, choices=range(1,7))
    p.add_argument("--limit", type=int, default=0)
    args = p.parse_args()
    words, known = load_inputs()
    stat_path = STATE / "local-status.json"
    paused = STATE / "pause-local.txt"
    start = time.time()
    tot_requests = 0
    with connect() as db:
        accepted = {r[0] for r in db.execute("SELECT word FROM lessons")}
        missing = words.keys() - known - accepted
        if args.pilot:
            ordered = [x for x in PILOT if x in missing]
        else:
            ordered = sorted(missing, key=lambda w:(words[w][0] or 9999999, w))
        if args.limit:
            ordered = ordered[:args.limit]
        selected, found = set(ordered), set()
        error = None
        phase = "running"

        def state():
            delta = time.time() - start
            atomic_json(stat_path, {"phase": phase, "accepted": len(accepted) + len(found),
                        "remaining": len(missing) - len(found), "selected": len(selected),
                        "new": len(found), "requests": tot_requests, "error": error,
                        "pilot": args.pilot, "updated_epoch": time.time(),
                        "words_per_minute": round(len(found) * 60 / max(delta,1),2)})

        state()
        try:
            bad_batches = 0
            for attempt in range(args.rounds):
                queue = [w for w in ordered if w not in found]
                width = max(1,args.batch_size if attempt == 0 else args.batch_size // (attempt+1))
                if not queue:
                    break
                for offset in range(0,len(queue),width):
                    if paused.exists():
                        phase = "paused"
                        return
                    targets = queue[offset:offset+width]
                    tot_requests += 1
                    try:
                        items, timings = call([[w, words[w][1]] for w in targets], attempt)
                    except (ValueError,KeyError,TypeError):
                        bad_batches += 1
                        if bad_batches >= 4:
                            raise RuntimeError("Four consecutive malformed local responses")
                        state()
                        continue
                    bad_batches = 0
                    count = 0
                    with db:
                        for item in items:
                            checked, issue = validate(item,set(targets)-found)
                            if checked:
                                word = checked["target"]
                                db.execute("INSERT OR IGNORE INTO lessons VALUES(?,?)",
                                           (word,json.dumps(checked,ensure_ascii=False)))
                                found.add(word)
                                count += 1
                            elif args.pilot:
                                print("PILOT REJECT",issue,item.get("target","?") if isinstance(item,dict) else "?",flush=True)
                    print(json.dumps({"batch":tot_requests,"targets":targets,"pass":count,
                                      "new":len(found),"tokens_s":timings.get("predicted_per_second")}),flush=True)
                    state()
            phase = "candidates_ready" if not (missing-found) else ("pilot_done" if args.pilot else "remaining_requires_review")
        except (OSError,RuntimeError,urllib.error.URLError) as exc:
            phase = "blocked"
            error = str(exc)
            raise
        finally:
            state()


if __name__ == "__main__":
    main()
