"""Built-in vocabulary packs shared by Web practice (mirrors the Android seed).

The ids and word ids match the Android `VocabularySeedData` insertion order so a
Web review and an Android review refer to the same (word_id, pack_id) pair.
"""

PACKS = [
    {"id": "CET4", "name": "大学英语四级 CET-4", "subtitle": "预置示例 · 四级词义与搭配"},
    {"id": "CET6", "name": "大学英语六级 CET-6", "subtitle": "预置示例 · 六级进阶词汇"},
    {"id": "KAOYAN_1", "name": "考研英语（一）", "subtitle": "预置示例 · 考研英语一词汇"},
    {"id": "KAOYAN_2", "name": "考研英语（二）", "subtitle": "预置示例 · 考研英语二词汇"},
    {"id": "DAILY", "name": "日常与旅游英语", "subtitle": "预置示例 · 日常交流与出行表达"},
    {"id": "ACADEMIC", "name": "学术与科技英语", "subtitle": "预置示例 · 学术与科技词汇"},
]

WORDS = [
    {
        "id": 1, "word": "address", "phonetic_us": "/əˈdres/", "phonetic_uk": "/əˈdres/",
        "meanings": [
            {"pos": "n.", "meaning": "地址；演讲；致辞"},
            {"pos": "v.", "meaning": "处理，解决；向…发表演说；写地址"},
        ],
        "examples": [
            {"en": "We must address the underlying causes of climate change immediately.",
             "zh": "我们必须立即解决气候变化的根本原因。"},
            {"en": "Please write your return address on the back of the envelope.",
             "zh": "请在信封背面写上你的回信地址。"},
        ],
        "cue": "熟词僻义：解决(问题)、发表演讲",
    },
    {
        "id": 2, "word": "compromise", "phonetic_us": "/ˈkɑːmprəmaɪz/", "phonetic_uk": "/ˈkɒmprəmaɪz/",
        "meanings": [
            {"pos": "n.", "meaning": "妥协，折中方案"},
            {"pos": "v.", "meaning": "妥协；危及，损害（声誉/安全）"},
        ],
        "examples": [
            {"en": "Weak passwords can seriously compromise your personal data security.",
             "zh": "弱密码会严重危及你的个人数据安全。"},
            {"en": "Both parties were unwilling to reach a compromise on the budget.",
             "zh": "双方都不愿在预算问题上达成妥协。"},
        ],
        "cue": "熟词僻义：危及，损害",
    },
    {
        "id": 3, "word": "exploit", "phonetic_us": "/ɪkˈsplɔɪt/", "phonetic_uk": "/ɪkˈsplɔɪt/",
        "meanings": [
            {"pos": "v.", "meaning": "剥削；充分利用，开发"},
            {"pos": "n.", "meaning": "英勇事迹，功绩；系统漏洞利用"},
        ],
        "examples": [
            {"en": "Companies should exploit AI tools responsibly to boost productivity.",
             "zh": "企业应负责任地充分利用人工智能工具来提升生产力。"},
            {"en": "The law aims to protect workers from being exploited.",
             "zh": "该法律旨在保护工人免受剥削。"},
        ],
        "cue": "区分积极义(充分利用)与消极义(剥削)",
    },
    {
        "id": 4, "word": "subtle", "phonetic_us": "/ˈsʌtl/", "phonetic_uk": "/ˈsʌtl/",
        "meanings": [{"pos": "adj.", "meaning": "微妙的，细微的；敏锐的；狡猾的"}],
        "examples": [
            {"en": "There is a subtle distinction between the two economic theories.",
             "zh": "这两种经济理论之间存在微妙的差异。"},
        ],
        "cue": "注意字母 b 不发音",
    },
    {
        "id": 5, "word": "paradigm", "phonetic_us": "/ˈpærədaɪm/", "phonetic_uk": "/ˈpærədaɪm/",
        "meanings": [{"pos": "n.", "meaning": "范式，典范，模式"}],
        "examples": [
            {"en": "Deep learning triggered a paradigm shift in natural language processing.",
             "zh": "深度学习引发了自然语言处理领域的范式转变。"},
        ],
        "cue": "高频搭配：paradigm shift",
    },
    {
        "id": 6, "word": "resilient", "phonetic_us": "/rɪˈzɪliənt/", "phonetic_uk": "/rɪˈzɪliənt/",
        "meanings": [{"pos": "adj.", "meaning": "有弹性的；能迅速恢复的，有韧性的"}],
        "examples": [
            {"en": "A resilient mindset helps learners recover quickly from exam setbacks.",
             "zh": "有韧性的心态能帮助学习者从考试挫折中迅速恢复。"},
        ],
        "cue": "阅读理解高频正能量形容词",
    },
    {
        "id": 7, "word": "mitigate", "phonetic_us": "/ˈmɪtɪɡeɪt/", "phonetic_uk": "/ˈmɪtɪɡeɪt/",
        "meanings": [{"pos": "v.", "meaning": "减轻，缓和，缓解"}],
        "examples": [
            {"en": "Early intervention can significantly mitigate the risk of forgetting.",
             "zh": "早期干预可以显著降低遗忘的风险。"},
        ],
        "cue": "同义替换常考：alleviate / ease",
    },
    {
        "id": 8, "word": "ambiguous", "phonetic_us": "/æmˈbɪɡjuəs/", "phonetic_uk": "/æmˈbɪɡjuəs/",
        "meanings": [{"pos": "adj.", "meaning": "模棱两可的，含糊不清的"}],
        "examples": [
            {"en": "The author's attitude toward the policy remains deliberately ambiguous.",
             "zh": "作者对该政策的态度依然刻意保持模棱两可。"},
        ],
        "cue": "考研阅读态度题核心词",
    },
    {
        "id": 9, "word": "itinerary", "phonetic_us": "/aɪˈtɪnəreri/", "phonetic_uk": "/aɪˈtɪnərəri/",
        "meanings": [{"pos": "n.", "meaning": "行程表，旅行计划"}],
        "examples": [
            {"en": "Let's finalize our travel itinerary before booking the hotel.",
             "zh": "预订酒店前我们先确定一下旅行行程表吧。"},
        ],
        "cue": "旅游出行必备词汇",
    },
    {
        "id": 10, "word": "feasible", "phonetic_us": "/ˈfiːzəbl/", "phonetic_uk": "/ˈfiːzəbl/",
        "meanings": [{"pos": "adj.", "meaning": "可行的，行得通的"}],
        "examples": [
            {"en": "Using spaced repetition is a highly feasible way to retain vocabulary.",
             "zh": "使用间隔重复法是保持词汇记忆非常可行的方法。"},
        ],
        "cue": "写作与阅读高频",
    },
]

# Word order inside each pack follows Android `packLinks` insertion order.
PACK_WORDS = {
    "CET4": [1, 2, 3, 8, 10],
    "CET6": [2, 4, 5, 6],
    "KAOYAN_1": [1, 2, 4, 7, 8],
    "KAOYAN_2": [3, 6, 10],
    "DAILY": [1, 9],
    "ACADEMIC": [3, 5, 7],
}

WORD_BY_ID = {w["id"]: w for w in WORDS}
PACK_BY_ID = {p["id"]: p for p in PACKS}


def pack_word_ids(pack_id: str) -> list[int]:
    return list(PACK_WORDS.get(pack_id, []))


def word_detail(word_id: int) -> dict | None:
    word = WORD_BY_ID.get(word_id)
    if word is None:
        return None
    examples = word["examples"]
    return {
        "id": word["id"],
        "word": word["word"],
        "phonetic_us": word["phonetic_us"],
        "phonetic_uk": word["phonetic_uk"],
        "phonetic": word["phonetic_us"] or word["phonetic_uk"],
        "meanings": word["meanings"],
        "examples": examples,
        "example": examples[0] if examples else None,
        "cue": word.get("cue", ""),
    }