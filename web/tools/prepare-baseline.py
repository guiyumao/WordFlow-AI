"""Generate the web's read-only WordFlow scene assets from the Android project.

No network access. Never copy a remote picture or remove source attribution here.
Run from a clean source tree: python3 web/tools/prepare-baseline.py
"""
import json
import re
from pathlib import Path
from shutil import copyfile

HERE = Path(__file__).resolve()
WEB = HERE.parents[1]
ANDROID = WEB.parent / "app" / "src" / "main"
OUTPUT = WEB / "public" / "baseline"
PACKS = (
    "memory_lessons.json",
    "learn_phrases.json",
    "scene_photo_lessons.json",
    "scene_cloud_lessons.json",
)
REQUIRED = ("target", "phrase", "meaning", "scene", "first", "firstZh",
            "second", "secondZh", "tip", "source")


def norm(value):
    return re.sub(r"[.!?。！？]+$", "", " ".join(value.lower().replace("’", "'").split())).strip()


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def save_json(path, content):
    path.write_text(json.dumps(content, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")


def main():
    lessons = {}
    for name in PACKS:
        for row in read_json(ANDROID / "res" / "raw" / name):
            if not all(isinstance(row.get(key), str) and row[key].strip() for key in REQUIRED):
                raise ValueError(f"{name}: invalid lesson row")
            key = norm(row["phrase"])
            if key in lessons and lessons[key] != row:
                raise ValueError(f"{name}: conflicting scene phrase {key}")
            lessons.setdefault(key, row)
    lexicon = ANDROID / "assets" / "lexicon" / "words.jsonl"
    with lexicon.open(encoding="utf-8") as source:
        lexicon_terms = {norm(json.loads(line)[0]) for line in source}
    covered = (set(lessons) | {norm(x["target"]) for x in lessons.values()}) & lexicon_terms

    photo_dir = ANDROID / "assets" / "scene_photos"
    photos = read_json(photo_dir / "manifest.json")
    filenames = set()
    photo_keys = set()
    for photo in photos:
        name = photo["file"]
        if not re.fullmatch(r"[a-zA-Z0-9_\-]+\.jpg", name) or name in filenames:
            raise ValueError(f"invalid or duplicate image filename: {name}")
        for key in ("author", "license", "licenseUrl", "source"):
            if not photo[key].strip():
                raise ValueError(f"{name}: missing picture credit {key}")
        stage = photo["stage"]
        lesson = lessons.get(norm(photo["phrase"]))
        photo_key = (photo["phrase"], stage, photo["sentence"])
        if (not lesson or photo["phrase"] != lesson["phrase"] or stage not in {"first", "second"} or
                photo["sentence"] != lesson[stage] or photo_key in photo_keys):
            raise ValueError(f"{name}: picture has no unique stage/sentence match")
        path = photo_dir / name
        if not path.read_bytes().startswith(b"\xff\xd8\xff"):
            raise ValueError(f"{name}: invalid JPEG header")
        photo_keys.add(photo_key)
        filenames.add(name)
    if not filenames or filenames != {path.name for path in photo_dir.glob("*.jpg")}:
        raise ValueError("Android scene photo manifest and JPEG folder disagree")
    if (len(covered), len(lessons)) != (819, 846):
        raise ValueError(f"unexpected Android baseline: {len(covered)} words, {len(lessons)} lessons, {len(photos)} photos")

    output_photos = OUTPUT / "photos"
    output_photos.mkdir(parents=True, exist_ok=True)
    for old in output_photos.glob("*.jpg"):
        if old.name not in filenames:
            old.unlink()
    for name in sorted(filenames):
        copyfile(photo_dir / name, output_photos / name)
    save_json(OUTPUT / "photos.json", photos)
    save_json(OUTPUT / "scenes.json", {
        "version": f"android-{len(covered)}-{len(lessons)}-{len(photos)}",
        "headwords": len(covered),
        "exercises": len(lessons),
        "photos": len(photos),
        "items": [{"id": "base:" + key, "version": 0, "content": value} for key, value in lessons.items()],
    })
    print(f"WordFlow Web baseline: {len(covered)} headwords / {len(lessons)} lessons / {len(photos)} licensed photos")


if __name__ == "__main__":
    main()
