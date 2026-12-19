import json
import collections
import sys

path = sys.argv[1] if len(sys.argv) > 1 else ".work/scene-prefill/probe200.json"
data = json.load(open(path, encoding="utf-8"))
items = data["items"]
failed = [item for item in items if item["status"] == "failed"]
print("counts:", data["counts"])
print("failed:", len(failed))
by_pos = collections.Counter(item["pos"] for item in failed)
print("failed pos:", dict(by_pos))
print("sample:", " ".join(f"{item['word']}({item['pos']})" for item in failed[:70]))
print("errors:", collections.Counter(item.get("error", "")[:40] for item in failed).most_common(5))
