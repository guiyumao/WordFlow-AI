"""Decode the four lesson-art atlases into 64 panels and audit them against memory_lessons.json.

Run with the backend venv plus tools/pydeps on PYTHONPATH:
  python tools/verify_scene_art.py
Outputs evidence under docs/acceptance/final/evidence/scene-media/.
"""
from __future__ import annotations

import csv
import json
import re
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageStat

ROOT = Path(__file__).resolve().parents[1]
RAW = ROOT / "app" / "src" / "main" / "res" / "raw"
OUT = ROOT / "docs" / "acceptance" / "final" / "evidence" / "scene-media"
FRAMES = OUT / "frames"

# Mirrors LessonArt.CUES (order is the panel index).
CUES = [
    "宿舍|寝室|dorm", "客服|快递|包裹|parcel", "钢琴|排练|piano", "房东|租房|landlord",
    "珊瑚|海岛|reef", "山谷|伐木|valley", "摄影|相片|photographer", "厨师|汤|chef",
    "课堂|教室|上课|classroom", "听歌|听音乐|唱片|streaming", "港口|码头|harbor", "烘焙|面包店|bakery",
    "幻灯片|答辩|投影|slides", "机场|航班|登机|flight|airport", "收件箱|实习生|inbox", "采访导演",
    "雨天旅行|旅行计划", "婴儿车|推车", "服务器|编程|写代码|coding", "骑车|自行车|cycling",
    "车站见|接站", "研讨会|seminar", "论文|截稿|essay", "球赛|足球|soccer",
    "暖气|供暖", "徒步|登山|hiking", "海报|poster", "乐队|band",
    "聚餐|晚餐|晚饭|dinner", "作业|复习功课|homework", "水瓶|瓶装水", "电量|电池快|battery",
    "网课|线上课|听力", "站台|火车站|地铁站|platform", "闹钟|起床|alarm", "开车|驾驶|driving",
    "邮件|电子邮箱|email", "收据|小票|receipt", "毕业典礼|graduation", "市长|mayor",
    "听众|演讲|audience", "影院|放映|cinema", "合影|合照|group photo", "病历|医院前台",
    "考场|作弊|exam hall", "小说|novel", "评委|奖杯|trophy", "退货|退款|refund",
    "篝火|露营|campfire", "飞行员|航空博物馆", "吉他|guitar", "打烊|餐厅关门",
    "洪水|水灾|flood", "出口商品|集装箱", "图书馆|自习室|library", "助学金|补助金",
    "城市天际线", "远程办公|视频会议|线上会议|remote work|会议|开会|经理|团队|谈判|协商|妥协|签约|合同"
    "|meeting|manager|negotiat|compromise|contract|conference", "行程|旅行|旅游|itinerary", "签证|护照|visa",
    "工厂|原型机|factory", "太阳能|solar", "面试|求职|job interview", "校园|大学生活|campus",
]


def normalize(text: str | None) -> str:
    if not text:
        return ""
    text = text.strip().lower().replace("\u2019", "'")
    text = re.sub(r"\s+", " ", text)
    return re.sub(r"[.!?。！？]+$", "", text).strip()


def find(sentence: str, term: str) -> bool:
    pattern = r"(?<![a-z'-])" + re.escape(term) + r"(?![a-z'-])"
    return re.compile(pattern, re.IGNORECASE).search(sentence) is not None


def match(text: str | None) -> int:
    if not text:
        return -1
    normal = normalize(text)
    best, length = -1, 0
    for index, cue_group in enumerate(CUES):
        for cue in cue_group.split("|"):
            if len(cue) <= length:
                continue
            hit = find(normal, cue) if cue[0] < "\x80" else (cue in normal)
            if hit:
                best, length = index, len(cue)
    return best


def art_frame(lesson: dict, second: bool, pairs: list[str]) -> int:
    phrase = lesson["phrase"]
    if "local" == lesson.get("source"):
        for i, pair in enumerate(pairs):
            if pair == phrase:
                return i * 2 + (1 if second else 0)
    key_zh = lesson["secondZh"] if second else lesson["firstZh"]
    key_en = lesson["second"] if second else lesson["first"]
    frame = match(key_zh)
    if frame < 0:
        frame = match(key_en)
    if frame < 0 and not second:
        frame = match(lesson.get("scene"))
    return frame


def average_hash(image: Image.Image) -> int:
    small = image.convert("L").resize((8, 8), Image.LANCZOS)
    pixels = list(small.getdata())
    mean = sum(pixels) / len(pixels)
    bits = 0
    for value in pixels:
        bits = (bits << 1) | (1 if value >= mean else 0)
    return bits


def hamming(a: int, b: int) -> int:
    return bin(a ^ b).count("1")


def main() -> int:
    FRAMES.mkdir(parents=True, exist_ok=True)
    sheets = sorted(RAW.glob("lesson_art_*.jpg"))
    if len(sheets) != 4:
        print(f"expected 4 atlases, found {len(sheets)}")
        return 1

    panels = []
    report = {"atlases": [], "frames": [], "pairs": [], "scenarios": []}
    for sheet_index, path in enumerate(sheets):
        image = Image.open(path).convert("RGB")
        width, height = image.size
        cell_w, cell_h = width // 4, height // 4
        report["atlases"].append({"file": path.name, "width": width, "height": height,
                                  "cell": [cell_w, cell_h]})
        for row in range(4):
            for col in range(4):
                index = sheet_index * 16 + row * 4 + col
                # Same 4px inset the app uses to avoid bleeding from neighbours.
                box = (col * cell_w + 4, row * cell_h + 4,
                       (col + 1) * cell_w - 4, (row + 1) * cell_h - 4)
                panel = image.crop(box)
                panel.save(FRAMES / f"frame_{index:02d}.png")
                gray = panel.convert("L")
                stat = ImageStat.Stat(gray)
                edges = gray.filter(ImageFilter.FIND_EDGES)
                sharpness = ImageStat.Stat(edges).stddev[0]
                colors = len(panel.resize((80, 80)).getcolors(80 * 80) or [])
                panels.append(panel)
                report["frames"].append({
                    "index": index, "sheet": sheet_index, "row": row, "col": col,
                    "mean": round(stat.mean[0], 1), "stddev": round(stat.stddev[0], 1),
                    "sharpness": round(sharpness, 2), "distinct_colors": colors,
                    "ahash": average_hash(panel),
                })

    # Duplicate / near-duplicate detection.
    for i in range(len(panels)):
        for j in range(i + 1, len(panels)):
            distance = hamming(average_hash(panels[i]), average_hash(panels[j]))
            if distance <= 4:
                report.setdefault("near_duplicates", []).append(
                    {"a": i, "b": j, "hamming": distance})

    # Contact sheets: 16 panels each, labelled with the frame index.
    for sheet in range(4):
        canvas = Image.new("RGB", (4 * 300, 4 * 300), "#111111")
        draw = ImageDraw.Draw(canvas)
        for slot in range(16):
            index = sheet * 16 + slot
            thumb = panels[index].copy()
            thumb.thumbnail((292, 282))
            x, y = (slot % 4) * 300 + 4, (slot // 4) * 300 + 16
            canvas.paste(thumb, (x, y))
            draw.text((x, y - 14), f"#{index:02d}", fill="#ffd166")
        canvas.save(OUT / f"contact_sheet_{sheet}.jpg", quality=88)

    lessons = json.loads((RAW / "memory_lessons.json").read_text(encoding="utf-8"))
    local_atlas_pairs = [item["phrase"] for item in lessons
                         if item["phrase"] != "walk the dog"]
    for lesson in lessons:
        if lesson["target"] == "dog" and lesson["phrase"] == "walk the dog":
            first, second = 64, 80
            if not (RAW / "learn_art.png").is_file() or not (
                    RAW.parent / "drawable" / "scene_dog_park.xml").is_file():
                print("missing bundled dog scene artwork")
                return 1
        else:
            first = art_frame(lesson, False, local_atlas_pairs)
            second = art_frame(lesson, True, local_atlas_pairs)
        report["pairs"].append({
            "phrase": lesson["phrase"], "scene": lesson["scene"],
            "first_frame": first, "second_frame": second,
            "first": lesson["first"], "second": lesson["second"],
        })

    # The 17 situations the acceptance brief asks about, using realistic model-style output.
    scenarios = [
        ("校园生活", "The dorm meeting ran late because we argued about the noise.", "宿舍会议开到很晚，因为我们为噪音争执不下。"),
        ("实习面试", "The intern opened her inbox and found the interview schedule.", "实习生打开收件箱，看到了面试安排。"),
        ("机场改签", "Our flight was cancelled, so we asked for a flexible itinerary.", "航班取消了，所以我们申请了灵活的行程。"),
        ("餐厅点餐", "The chef sent out a free bowl of soup while we waited.", "我们等餐时，厨师免费送了一碗汤。"),
        ("图书馆学习", "She booked a seat in the library to finish her essay.", "她在图书馆订了座位来完成论文。"),
        ("宿舍生活", "The landlord fixed the heating before the exam week.", "房东在考试周前修好了暖气。"),
        ("编程开发", "The server crashed again, so we kept coding until midnight.", "服务器又崩了，我们一直写代码到半夜。"),
        ("毕业答辩", "He clicked to the last slide of his graduation defence.", "他点到毕业答辩的最后一页幻灯片。"),
        ("公司会议", "The manager asked the team to address the issue before Friday.", "经理要求团队在周五前解决这个问题。"),
        ("商务谈判", "Both sides finally reached a compromise on the price.", "双方最终在价格上达成了妥协。"),
        ("医院挂号", "The nurse at the hospital desk asked for my medical record.", "医院前台的护士要我的病历。"),
        ("出国旅行", "My visa arrived two days before the trip.", "签证在出发前两天到了。"),
        ("购物退款", "The shop agreed to a refund once I showed the receipt.", "我出示收据后，商店同意退款。"),
        ("体育比赛", "The soccer team scored in the last minute of the match.", "足球队在比赛最后一分钟进球。"),
        ("音乐排练", "The band practised the same chorus for an hour.", "乐队把同一段副歌练了一个小时。"),
        ("日常交流", "We had dinner together and talked about the plan.", "我们一起吃晚饭，聊了聊这个计划。"),
        ("未收录的新场景", "The submarine mechanic repaired the sonar array at dawn.", "潜艇机械师在黎明修好了声呐阵列。"),
    ]
    for name, en, zh in scenarios:
        frame = match(zh)
        if frame < 0:
            frame = match(en)
        report["scenarios"].append({"scene": name, "en": en, "zh": zh, "frame": frame,
                                    "cue": CUES[frame] if frame >= 0 else None})

    with (OUT / "scene_art_report.json").open("w", encoding="utf-8") as handle:
        json.dump(report, handle, ensure_ascii=False, indent=2)

    with (OUT / "scene_mapping.csv").open("w", encoding="utf-8-sig", newline="") as handle:
        writer = csv.writer(handle)
        writer.writerow(["phrase", "scene", "first_frame", "second_frame", "first", "second"])
        for row in report["pairs"]:
            writer.writerow([row["phrase"], row["scene"], row["first_frame"],
                             row["second_frame"], row["first"], row["second"]])

    with (OUT / "scenario_matching.csv").open("w", encoding="utf-8-sig", newline="") as handle:
        writer = csv.writer(handle)
        writer.writerow(["scene", "frame", "cue", "en", "zh"])
        for row in report["scenarios"]:
            writer.writerow([row["scene"], row["frame"], row["cue"], row["en"], row["zh"]])

    flat = [f["stddev"] for f in report["frames"]]
    print(f"atlases={len(report['atlases'])} frames={len(report['frames'])}")
    print(f"min_stddev={min(flat):.1f} max_stddev={max(flat):.1f}")
    print(f"near_duplicates={len(report.get('near_duplicates', []))}")
    unmatched = [s for s in report["scenarios"] if s["frame"] < 0]
    print(f"unmatched_scenarios={len(unmatched)}")
    for row in report["scenarios"]:
        print(f"  {row['scene']:<8} -> #{row['frame']:02d} {row['cue']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())