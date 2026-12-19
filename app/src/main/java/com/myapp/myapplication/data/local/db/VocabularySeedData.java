package com.myapp.myapplication.data.local.db;

import com.myapp.myapplication.data.local.dao.VocabularyPackDao;
import com.myapp.myapplication.data.local.dao.WordCollectionDao;
import com.myapp.myapplication.data.local.dao.WordDao;
import com.myapp.myapplication.data.local.entity.PackWordEntity;
import com.myapp.myapplication.data.local.entity.VocabularyPackEntity;
import com.myapp.myapplication.data.local.entity.WordCollectionEntity;
import com.myapp.myapplication.data.local.entity.WordEntity;
import com.myapp.myapplication.data.local.entity.WordExampleEntity;
import com.myapp.myapplication.data.local.entity.WordSenseEntity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Seeds initial multi-system vocabulary packs and representative multi-sense words on first launch.
 */
public final class VocabularySeedData {

    private VocabularySeedData() {
    }

    public static void seedIfEmpty(AppDatabase db) {
        synchronized (SeedLock.LOCK) {
            if (db.vocabularyPackDao().countPacksSync() > 0) {
                return;
            }
            db.runInTransaction(() -> seedPacks(db));
        }
    }

    private static void seedPacks(AppDatabase db) {
        VocabularyPackDao packDao = db.vocabularyPackDao();
        if (packDao.countPacksSync() > 0) {
            return;
        }

        {
            List<VocabularyPackEntity> packs = Arrays.asList(
                    new VocabularyPackEntity("CET4", "CET4", "大学英语四级 CET-4", "预置示例 · 四级词义与搭配", 0, 1),
                    new VocabularyPackEntity("CET6", "CET6", "大学英语六级 CET-6", "预置示例 · 六级进阶词汇", 0, 1),
                    new VocabularyPackEntity("KAOYAN_1", "KAOYAN_1", "考研英语（一）", "预置示例 · 考研英语一词汇", 0, 1),
                    new VocabularyPackEntity("KAOYAN_2", "KAOYAN_2", "考研英语（二）", "预置示例 · 考研英语二词汇", 0, 1),
                    new VocabularyPackEntity("DAILY", "DAILY", "日常与旅游英语", "预置示例 · 日常交流与出行表达", 0, 1),
                    new VocabularyPackEntity("ACADEMIC", "ACADEMIC", "学术与科技英语", "预置示例 · 学术与科技词汇", 0, 1)
            );
            packDao.insertPacks(packs);

            WordDao wordDao = db.wordDao();
            List<PackWordEntity> packLinks = new ArrayList<>();

            // 1. address (Shared across CET4, KAOYAN_1, DAILY — classic polysemy / 熟词僻义)
            long wAddress = insertWordWithDetails(wordDao,
                    new WordEntity("address", "/əˈdres/", "/əˈdres/", "ad-(向) + dress(整理)", "B1", 420),
                    Arrays.asList(
                            new WordSenseEntity(0, "n.", "地址；演讲；致辞", "the details of where someone lives; a formal speech", "[\"location\",\"speech\"]", "[]", "[\"email address\",\"deliver an address\"]", 1),
                            new WordSenseEntity(0, "v.", "处理，解决；向…发表演说；写地址", "to deal with a matter or problem; to speak to a group", "[\"tackle\",\"resolve\",\"handle\"]", "[\"ignore\",\"neglect\"]", "[\"address the issue\",\"address the audience\"]", 2)
                    ),
                    Arrays.asList(
                            new WordExampleEntity(0, null, "We must address the underlying causes of climate change immediately.", "我们必须立即解决气候变化的根本原因。", "KAOYAN_1"),
                            new WordExampleEntity(0, null, "Please write your return address on the back of the envelope.", "请在信封背面写上你的回信地址。", "DAILY")
                    ));
            packLinks.add(new PackWordEntity("CET4", wAddress, 5, "高频动词义：处理/解决", 1));
            packLinks.add(new PackWordEntity("KAOYAN_1", wAddress, 5, "考研阅读常考熟词僻义：解决(问题)、发表演讲", 1));
            packLinks.add(new PackWordEntity("DAILY", wAddress, 4, "日常邮寄与地址表达", 1));

            // 2. compromise
            long wCompromise = insertWordWithDetails(wordDao,
                    new WordEntity("compromise", "/ˈkɑːmprəmaɪz/", "/ˈkɒmprəmaɪz/", "com-(共同) + promise(承诺)", "B2", 1450),
                    Arrays.asList(
                            new WordSenseEntity(0, "n.", "妥协，折中方案", "an agreement reached by each side making concessions", "[\"settlement\",\"concession\"]", "[\"confrontation\"]", "[\"reach a compromise\"]", 1),
                            new WordSenseEntity(0, "v.", "妥协；危及，损害（声誉/安全）", "to settle a dispute; to weaken or harm by unwise action", "[\"undermine\",\"jeopardize\"]", "[\"safeguard\"]", "[\"compromise privacy\",\"compromise one's principles\"]", 2)
                    ),
                    Arrays.asList(
                            new WordExampleEntity(0, null, "Weak passwords can seriously compromise your personal data security.", "弱密码会严重危及你的个人数据安全。", "CET6"),
                            new WordExampleEntity(0, null, "Both parties were unwilling to reach a compromise on the budget.", "双方都不愿在预算问题上达成妥协。", "CET4")
                    ));
            packLinks.add(new PackWordEntity("CET4", wCompromise, 4, "核心义：妥协", 1));
            packLinks.add(new PackWordEntity("CET6", wCompromise, 5, "熟词僻义：危及，损害", 1));
            packLinks.add(new PackWordEntity("KAOYAN_1", wCompromise, 5, "阅读高频：危害(安全/利益)", 1));

            // 3. exploit
            long wExploit = insertWordWithDetails(wordDao,
                    new WordEntity("exploit", "/ɪkˈsplɔɪt/", "/ɪkˈsplɔɪt/", "ex-(出) + ploit(折叠->展开)", "B2", 1820),
                    Arrays.asList(
                            new WordSenseEntity(0, "v.", "剥削；充分利用，开发", "to use something unfairly; to make full use of a resource", "[\"utilize\",\"abuse\",\"leverage\"]", "[\"waste\"]", "[\"exploit natural resources\",\"exploit loopholes\"]", 1),
                            new WordSenseEntity(0, "n.", "英勇事迹，功绩；系统漏洞利用", "a bold or daring feat", "[\"feat\",\"achievement\"]", "[]", "[\"daring exploits\"]", 2)
                    ),
                    Arrays.asList(
                            new WordExampleEntity(0, null, "Companies should exploit AI tools responsibly to boost productivity.", "企业应负责任地充分利用人工智能工具来提升生产力。", "ACADEMIC"),
                            new WordExampleEntity(0, null, "The law aims to protect workers from being exploited.", "该法律旨在保护工人免受剥削。", "CET4")
                    ));
            packLinks.add(new PackWordEntity("CET4", wExploit, 4, "剥削；开发利用", 1));
            packLinks.add(new PackWordEntity("KAOYAN_2", wExploit, 5, "区分积极义(充分利用)与消极义(剥削)", 1));
            packLinks.add(new PackWordEntity("ACADEMIC", wExploit, 4, "科技文献常用：利用/开发", 1));

            // 4. subtle
            long wSubtle = insertWordWithDetails(wordDao,
                    new WordEntity("subtle", "/ˈsʌtl/", "/ˈsʌtl/", "sub-(在下面) + tle(织)", "C1", 2310),
                    Arrays.asList(
                            new WordSenseEntity(0, "adj.", "微妙的，细微的；敏锐的；狡猾的", "delicate, faint, or difficult to analyze or describe", "[\"delicate\",\"nuanced\",\"faint\"]", "[\"obvious\",\"blatant\"]", "[\"subtle difference\",\"subtle hint\"]", 1)
                    ),
                    Arrays.asList(
                            new WordExampleEntity(0, null, "There is a subtle distinction between the two economic theories.", "这两种经济理论之间存在微妙的差异。", "KAOYAN_1")
                    ));
            packLinks.add(new PackWordEntity("CET6", wSubtle, 5, "注意字母 b 不发音", 1));
            packLinks.add(new PackWordEntity("KAOYAN_1", wSubtle, 5, "长难句与选项辨析高频形容词", 1));

            // 5. paradigm
            long wParadigm = insertWordWithDetails(wordDao,
                    new WordEntity("paradigm", "/ˈpærədaɪm/", "/ˈpærədaɪm/", "para-(旁边) + digm(显示)", "C1", 3400),
                    Arrays.asList(
                            new WordSenseEntity(0, "n.", "范式，典范，模式", "a typical example or pattern of something; a model", "[\"model\",\"framework\",\"archetype\"]", "[]", "[\"paradigm shift\"]", 1)
                    ),
                    Arrays.asList(
                            new WordExampleEntity(0, null, "Deep learning triggered a paradigm shift in natural language processing.", "深度学习引发了自然语言处理领域的范式转变。", "ACADEMIC")
                    ));
            packLinks.add(new PackWordEntity("CET6", wParadigm, 4, "高频搭配：paradigm shift", 1));
            packLinks.add(new PackWordEntity("ACADEMIC", wParadigm, 5, "学术写作核心词", 1));

            // 6. resilient
            long wResilient = insertWordWithDetails(wordDao,
                    new WordEntity("resilient", "/rɪˈzɪliənt/", "/rɪˈzɪliənt/", "re-(回) + sil(跳) + -ient", "C1", 2890),
                    Arrays.asList(
                            new WordSenseEntity(0, "adj.", "有弹性的；能迅速恢复的，有韧性的", "able to withstand or recover quickly from difficult conditions", "[\"adaptable\",\"tough\",\"flexible\"]", "[\"fragile\",\"vulnerable\"]", "[\"resilient economy\",\"resilient supply chain\"]", 1)
                    ),
                    Arrays.asList(
                            new WordExampleEntity(0, null, "A resilient mindset helps learners recover quickly from exam setbacks.", "有韧性的心态能帮助学习者从考试挫折中迅速恢复。", "KAOYAN_2")
                    ));
            packLinks.add(new PackWordEntity("CET6", wResilient, 5, "阅读理解高频正能量形容词", 1));
            packLinks.add(new PackWordEntity("KAOYAN_2", wResilient, 5, "经济/心理话题高频", 1));

            // 7. mitigate
            long wMitigate = insertWordWithDetails(wordDao,
                    new WordEntity("mitigate", "/ˈmɪtɪɡeɪt/", "/ˈmɪtɪɡeɪt/", "mit-(温和) + -igate(使)", "C1", 3150),
                    Arrays.asList(
                            new WordSenseEntity(0, "v.", "减轻，缓和，缓解", "to make something less severe, harmful, or painful", "[\"alleviate\",\"ease\",\"lessen\"]", "[\"aggravate\",\"intensify\"]", "[\"mitigate the risk\",\"mitigate the impact\"]", 1)
                    ),
                    Arrays.asList(
                            new WordExampleEntity(0, null, "Early intervention can significantly mitigate the risk of forgetting.", "早期干预可以显著降低遗忘的风险。", "ACADEMIC")
                    ));
            packLinks.add(new PackWordEntity("KAOYAN_1", wMitigate, 5, "同义替换常考：alleviate / ease", 1));
            packLinks.add(new PackWordEntity("ACADEMIC", wMitigate, 5, "写作高分替换词（替换 reduce）", 1));

            // 8. ambiguous
            long wAmbiguous = insertWordWithDetails(wordDao,
                    new WordEntity("ambiguous", "/æmˈbɪɡjuəs/", "/æmˈbɪɡjuəs/", "ambi-(两) + ig(驱使) + -ous", "B2", 2650),
                    Arrays.asList(
                            new WordSenseEntity(0, "adj.", "模棱两可的，含糊不清的", "open to more than one interpretation; unclear", "[\"vague\",\"unclear\",\"equivocal\"]", "[\"explicit\",\"unambiguous\"]", "[\"ambiguous attitude\",\"remain ambiguous\"]", 1)
                    ),
                    Arrays.asList(
                            new WordExampleEntity(0, null, "The author's attitude toward the policy remains deliberately ambiguous.", "作者对该政策的态度依然刻意保持模棱两可。", "KAOYAN_1")
                    ));
            packLinks.add(new PackWordEntity("CET4", wAmbiguous, 4, "态度题高频干扰/正确选项词", 1));
            packLinks.add(new PackWordEntity("KAOYAN_1", wAmbiguous, 5, "考研阅读态度题核心词", 1));

            // 9. itinerary
            long wItinerary = insertWordWithDetails(wordDao,
                    new WordEntity("itinerary", "/aɪˈtɪnəreri/", "/aɪˈtɪnərəri/", "itiner-(旅行) + -ary", "B2", 4100),
                    Arrays.asList(
                            new WordSenseEntity(0, "n.", "行程表，旅行计划", "a planned route or journey", "[\"schedule\",\"route\"]", "[]", "[\"travel itinerary\",\"flexible itinerary\"]", 1)
                    ),
                    Arrays.asList(
                            new WordExampleEntity(0, null, "Let's finalize our travel itinerary before booking the hotel.", "预订酒店前我们先确定一下旅行行程表吧。", "DAILY")
                    ));
            packLinks.add(new PackWordEntity("DAILY", wItinerary, 5, "旅游出行必备词汇", 1));

            // 10. feasible
            long wFeasible = insertWordWithDetails(wordDao,
                    new WordEntity("feasible", "/ˈfiːzəbl/", "/ˈfiːzəbl/", "feas-(做) + -ible(可…的)", "B2", 1980),
                    Arrays.asList(
                            new WordSenseEntity(0, "adj.", "可行的，行得通的", "possible to do easily or conveniently", "[\"viable\",\"practicable\",\"achievable\"]", "[\"impractical\",\"unfeasible\"]", "[\"economically feasible\",\"feasible solution\"]", 1)
                    ),
                    Arrays.asList(
                            new WordExampleEntity(0, null, "Using spaced repetition is a highly feasible way to retain vocabulary.", "使用间隔重复法是保持词汇记忆非常可行的方法。", "CET4")
                    ));
            packLinks.add(new PackWordEntity("CET4", wFeasible, 5, "写作与阅读高频", 1));
            packLinks.add(new PackWordEntity("KAOYAN_2", wFeasible, 4, "商业与方案论证常用", 1));

            packDao.insertPackWords(packLinks);
            for (VocabularyPackEntity pack : packs) {
                packDao.refreshPackSize(pack.id);
            }

            // Seed default custom collections
            WordCollectionDao collectionDao = db.wordCollectionDao();
            collectionDao.insertCollection(new WordCollectionEntity("高频易错熟词僻义", "真题中常考但容易按基础词义误判的单词", System.currentTimeMillis()));
            collectionDao.insertCollection(new WordCollectionEntity("写作高分替换词", "可用于四六级与考研作文升级表达的词汇", System.currentTimeMillis()));
        }
    }

    private static long insertWordWithDetails(WordDao wordDao,
                                              WordEntity word,
                                              List<WordSenseEntity> senses,
                                              List<WordExampleEntity> examples) {
        long wordId = wordDao.insertWord(word);
        if (wordId == -1) {
            Long existingId = wordDao.findWordIdByText(word.word);
            wordId = existingId != null ? existingId : 0;
        }
        if (wordId <= 0) {
            return 0;
        }
        for (WordSenseEntity sense : senses) {
            sense.wordId = wordId;
            wordDao.insertSense(sense);
        }
        for (WordExampleEntity ex : examples) {
            ex.wordId = wordId;
        }
        wordDao.insertExamples(examples);
        return wordId;
    }
}
