package com.myapp.myapplication.core.ai;

/** Art is ordered by sheet, row, then column. Each original lesson owns two frames. */
public final class LessonArt {
    private LessonArt() {}
    // Dog uses the existing vocabulary photo and an original park illustration.
    public static final int DOG_MORNING_FRAME = 64;
    public static final int DOG_PARK_FRAME = 80;
    private static final String[] PAIRS = {
        "address the issue",
        "reach a compromise",
        "exploit natural resources",
        "subtle difference",
        "paradigm shift",
        "resilient supply chain",
        "mitigate the risk",
        "remain ambiguous",
        "flexible itinerary",
        "feasible solution",
        "look forward to",
        "put off",
        "take into account",
        "come up with",
        "make up for",
        "run out of",
        "pay attention to",
        "get used to",
        "email address",
        "deliver an address",
        "address the audience",
        "compromise privacy",
        "compromise one's principles",
        "exploit loopholes",
        "daring exploits",
        "subtle hint",
        "resilient economy",
        "mitigate the impact",
        "ambiguous attitude",
        "travel itinerary",
        "economically feasible"
    };

    // Match concrete details first. Never reuse a first-scene label for the transfer question.
    private static final String[] CUES = {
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
                + "|meeting|manager|negotiat|compromise|contract|conference", "行程|旅行|旅游|itinerary", "签证|护照|visa",
        "工厂|原型机|factory", "太阳能|solar", "面试|求职|job interview", "校园|大学生活|campus"
    };

    public static int frame(MemoryLesson lesson, boolean second) {
        if (OfflineWordPractice.SOURCE.equals(lesson.source) || "supplement".equals(lesson.source)) return -1;
        if ("local".equals(lesson.source)) {
            if ("dog".equals(lesson.target) && "walk the dog".equals(lesson.phrase))
                return second ? DOG_PARK_FRAME : DOG_MORNING_FRAME;
            for (int i = 0; i < PAIRS.length; i++)
                if (PAIRS[i].equals(lesson.phrase)) return i * 2 + (second ? 1 : 0);
        }
        int id = match(second ? lesson.secondZh : lesson.firstZh);
        if (id < 0) id = match(second ? lesson.second : lesson.first);
        return id < 0 && !second ? match(lesson.scene) : id;
    }

    /**
     * Words handed to {@link SceneMotion}: the scene label, the sentence of the current step and
     * the collocation. Together they decide rain / snow / fire / water ambience for the shot.
     */
    public static String[] motionHints(MemoryLesson lesson, boolean second) {
        if (lesson == null) return new String[0];
        return new String[]{lesson.scene, second ? lesson.secondZh : lesson.firstZh,
                second ? lesson.second : lesson.first, lesson.phrase, lesson.meaning};
    }

    private static int match(String text) {
        if (text == null) return -1;
        String normalized = MemoryLesson.normalize(text);
        int best = -1, length = 0;
        for (int i = 0; i < CUES.length; i++) {
            for (String cue : CUES[i].split("[|]")) {
                if (cue.length() <= length) continue;
                boolean hit = cue.charAt(0) < 128 ? MemoryLesson.find(normalized, cue).find()
                        : normalized.contains(cue);
                if (hit) {
                    best = i;
                    length = cue.length();
                }
            }
        }
        return best;
    }
}
