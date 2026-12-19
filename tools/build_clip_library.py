#!/usr/bin/env python3
"""Build the offline film-clip library for 英文影视片段学单词.

Source material: Tears of Steel (Blender Foundation, CC BY 3.0), 480p VP9 transcode
downloaded from Wikimedia Commons, plus the official English TimedText track.

The script only cuts, downscales and re-encodes the marked windows, then writes
app/src/main/assets/clips/clips.json so the app never needs the network.

Usage:
    python tools/build_clip_library.py --work .work/clips --out app/src/main/assets/clips
"""
from __future__ import annotations

import argparse
import json
import re
import shutil
import subprocess
import sys
from pathlib import Path

FILM = {
    "title": "Tears of Steel",
    "year": 2012,
    "author": "Blender Foundation",
    "license": "CC BY 3.0",
    "source": "https://commons.wikimedia.org/wiki/File:Tears_of_Steel_1080p.webm",
    "note": "片段仅用于语言学习，署名见片尾与关于页",
}

# SRT cue numbers are referenced from the downloaded English track so the timing
# can never drift from the picture.
CLIPS = [
    {
        "id": "tos_jerk",
        "title": "你是个混蛋，Thom",
        "scene": "工作室争吵",
        "start": "00:00:23,000",
        "end": "00:00:34,400",
        "cues": [1, 2, 3, 4],
        "coverFrame": 59,
        "zh": {
            1: "你是个混蛋，Thom。",
            2: "听着，Celia，我们得追随自己的热爱；",
            3: "你有你的机器人研究，而我只想在太空这件事上酷一把。",
            4: "你为什么不干脆承认，你就是被我这条机器手吓到了？",
        },
        "words": [
            {"w": "jerk", "pos": "n.", "zh": "混蛋，蠢货", "line": 1},
            {"w": "passion", "pos": "n.", "zh": "热爱；激情", "line": 2},
            {"w": "robotics", "pos": "n.", "zh": "机器人技术", "line": 3},
            {"w": "awesome", "pos": "adj.", "zh": "了不起的，极好的", "line": 3},
            {"w": "admit", "pos": "v.", "zh": "承认", "line": 4},
            {"w": "freaked out", "pos": "phr.", "zh": "被吓到，惊慌失措", "match": "freaked out", "line": 4},
        ],
    },
    {
        "id": "tos_nightmares",
        "title": "我老做噩梦",
        "scene": "情绪爆发",
        "start": "00:00:37,000",
        "end": "00:00:45,200",
        "cues": [7, 8, 9],
        "coverFrame": 5,
        "zh": {
            7: "我是被吓到了！我老做噩梦，梦见自己被追……",
            8: "被那些巨大的、机器人的死亡之爪追……",
            9: "随便吧，Thom。我们完了。",
        },
        "words": [
            {"w": "nightmare", "pos": "n.", "zh": "噩梦", "line": 1},
            {"w": "chase", "pos": "v.", "zh": "追赶，追逐", "match": "chased", "line": 1},
            {"w": "giant", "pos": "adj.", "zh": "巨大的", "line": 2},
            {"w": "claw", "pos": "n.", "zh": "爪子", "match": "claws", "line": 2},
            {"w": "whatever", "pos": "adv.", "zh": "随便吧；管他呢", "line": 3},
            {"w": "be done", "pos": "phr.", "zh": "结束了，到此为止", "match": "We're done", "line": 3},
        ],
    },
    {
        "id": "tos_tender",
        "title": "对她温柔一点",
        "scene": "片场指导",
        "start": "00:03:51,000",
        "end": "00:04:08,400",
        "cues": [26, 27, 28, 29, 30, 31, 32],
        "coverFrame": 43,
        "zh": {
            26: "她来了。",
            27: "就是现在。",
            28: "你爱她。",
            29: "她就是你的热爱！",
            30: "对她温柔一点。",
            31: "要真诚！呃——要温柔。",
            32: "让她重新想起爱是什么。",
        },
        "words": [
            {"w": "tender", "pos": "adj.", "zh": "温柔的，体贴的", "line": 5},
            {"w": "honest", "pos": "adj.", "zh": "诚实的，真诚的", "line": 6},
            {"w": "remind", "pos": "v.", "zh": "提醒，使想起", "line": 7},
            {"w": "passion", "pos": "n.", "zh": "热爱；激情", "line": 4},
            {"w": "love", "pos": "n./v.", "zh": "爱，热爱", "line": 7},
        ],
    },
    {
        "id": "tos_broke_heart",
        "title": "你伤了我的心",
        "scene": "机器人与女孩",
        "start": "00:06:21,000",
        "end": "00:06:37,400",
        "cues": [54, 55, 56, 57, 58, 59, 60],
        "coverFrame": 62,
        "zh": {
            54: "不——！",
            55: "你伤了我的心。",
            56: "我知道。",
            57: "你把我忘在了地球上。",
            58: "我知道。",
            59: "我真该把你碾碎。",
            60: "我——",
        },
        "words": [
            {"w": "break one's heart", "pos": "phr.", "zh": "伤某人的心", "match": "broke my heart", "line": 2},
            {"w": "forget", "pos": "v.", "zh": "忘记", "match": "forgot", "line": 4},
            {"w": "crush", "pos": "v.", "zh": "压碎，碾碎", "line": 6},
            {"w": "earth", "pos": "n.", "zh": "地球", "line": 4},
        ],
    },
    {
        "id": "tos_lesson",
        "title": "值得吸取的教训",
        "scene": "结尾独白",
        "start": "00:09:19,000",
        "end": "00:09:27,600",
        "cues": [74, 75, 76],
        "coverFrame": 54,
        "zh": {
            74: "你知道。",
            75: "这件事里有一个值得吸取的教训。",
            76: "本来还可能更糟。",
        },
        "words": [
            {"w": "lesson", "pos": "n.", "zh": "教训；课", "line": 2},
            {"w": "learn", "pos": "v.", "zh": "学到，学习", "match": "learned", "line": 2},
            {"w": "worse", "pos": "adj.", "zh": "更糟的", "line": 3},
            {"w": "could have gone worse", "pos": "phr.", "zh": "本来可能更糟", "match": "Could'a gone worse", "line": 3},
        ],
    },
    {
        "id": "tos_abort",
        "title": "舰长，我们必须中止",
        "scene": "控制室警报",
        "start": "00:08:24,000",
        "end": "00:08:29,600",
        "cues": [69, 70],
        "coverFrame": 18,
        "zh": {
            69: "记忆覆盖，百分之九十。",
            70: "舰长！我们必须中止！",
        },
        "words": [
            {"w": "overwrite", "pos": "v.", "zh": "覆盖，重写", "line": 1},
            {"w": "abort", "pos": "v.", "zh": "中止，终止", "line": 2},
            {"w": "captain", "pos": "n.", "zh": "舰长；队长", "line": 2},
        ],
    },
]

TIME = re.compile(r"(\d+):(\d+):(\d+)[,.](\d+)")


def ms(stamp: str) -> int:
    m = TIME.fullmatch(stamp.strip())
    if not m:
        raise ValueError("bad timestamp: " + stamp)
    h, mi, s, frac = (int(x) for x in m.groups())
    return ((h * 60 + mi) * 60 + s) * 1000 + frac


def parse_srt(text: str) -> dict[int, tuple[int, int, str]]:
    cues: dict[int, tuple[int, int, str]] = {}
    for block in text.replace("\r", "").split("\n\n"):
        lines = [l for l in block.split("\n") if l.strip()]
        if len(lines) < 3 or not lines[0].strip().isdigit():
            continue
        start, end = (part.strip() for part in lines[1].split("-->"))
        cues[int(lines[0])] = (ms(start), ms(end), " ".join(l.strip() for l in lines[2:]))
    return cues


def ffmpeg() -> str:
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except ImportError:
        found = shutil.which("ffmpeg")
        if not found:
            sys.exit("ffmpeg not found: pip install imageio-ffmpeg")
        return found


def main() -> int:
    root = Path(__file__).resolve().parent.parent
    ap = argparse.ArgumentParser()
    ap.add_argument("--work", default=str(root / ".work" / "clips"))
    ap.add_argument("--out", default=str(root / "app" / "src" / "main" / "assets" / "clips"))
    ap.add_argument("--video", default="tos_480p.webm")
    ap.add_argument("--srt", default="tos_en.srt")
    args = ap.parse_args()

    work, out = Path(args.work), Path(args.out)
    video, srt = work / args.video, work / args.srt
    if not video.is_file():
        sys.exit(f"missing source video: {video}")
    cues = parse_srt(srt.read_text(encoding="utf-8-sig"))
    out.mkdir(parents=True, exist_ok=True)
    exe = ffmpeg()

    library = {"version": 1, "film": FILM, "clips": []}
    for clip in CLIPS:
        start, end = ms(clip["start"]), ms(clip["end"])
        name = clip["id"] + ".mp4"
        target = out / name
        span = (end - start) / 1000.0
        cmd = [
            exe, "-hide_banner", "-loglevel", "error", "-y",
            "-ss", f"{start / 1000:.3f}", "-i", str(video), "-t", f"{span:.3f}",
            "-vf", "scale=640:-2:flags=lanczos",
            "-c:v", "libx264", "-preset", "slow", "-crf", "25", "-profile:v", "main",
            "-pix_fmt", "yuv420p", "-g", "48", "-c:a", "aac", "-b:a", "96k", "-ac", "2",
            "-movflags", "+faststart", str(target),
        ]
        subprocess.run(cmd, check=True)

        lines = []
        for index in clip["cues"]:
            if index not in cues:
                sys.exit(f"missing cue {index} in {srt.name}")
            s, e, en = cues[index]
            if s < start or e > end:
                sys.exit(f"cue {index} falls outside clip {clip['id']}")
            lines.append({
                "startMs": s - start,
                "endMs": e - start,
                "en": en,
                "zh": clip["zh"][index],
            })
        words = []
        for word in clip["words"]:
            words.append({
                "w": word["w"],
                "pos": word["pos"],
                "zh": word["zh"],
                "match": word.get("match", word["w"]),
                "line": word["line"],
            })
        library["clips"].append({
            "id": clip["id"],
            "title": clip["title"],
            "scene": clip["scene"],
            "asset": "clips/" + name,
            "durationMs": end - start,
            "coverFrame": clip["coverFrame"],
            "lines": lines,
            "words": words,
        })
        print(f"{name:<22} {span:5.1f}s {target.stat().st_size / 1024:7.1f}KB "
              f"{len(lines)} lines {len(words)} words")

    (out / "clips.json").write_text(json.dumps(library, ensure_ascii=False, indent=2) + "\n",
                                    encoding="utf-8")
    total = sum(p.stat().st_size for p in out.glob("*.mp4"))
    print(f"clips.json written, {len(library['clips'])} clips, {total / 1024 / 1024:.2f}MB video")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
