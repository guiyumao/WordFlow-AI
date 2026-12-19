package com.myapp.myapplication.data.local.db;

import com.google.gson.Gson;
import com.myapp.myapplication.data.local.dao.ExamDao;
import com.myapp.myapplication.data.local.entity.ExamPaperEntity;
import com.myapp.myapplication.data.remote.dto.ExamDtos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Four original, abridged practice papers written for this project.
 *
 * <p>Rules that this file follows and that must not be relaxed:</p>
 * <ul>
 *   <li>Every paper is tagged {@code ORIGINAL_MOCK}. None of them may ever be presented as an
 *       official past paper, and their titles state that they are abridged (缩编).</li>
 *   <li>Each question carries a single unambiguous answer, four plausible options and an
 *       analysis that points back at the passage or at the collocation being tested.</li>
 *   <li>Papers are inserted only when their fixed id is absent, so re-seeding never overwrites a
 *       learner's attempt history or completion flag.</li>
 * </ul>
 */
public final class ExamOriginalPapers {

    public static final String CET4_ID = "orig-cet4-abridged-v1";
    public static final String CET6_ID = "orig-cet6-abridged-v1";
    public static final String KY1_ID = "orig-ky1-abridged-v1";
    public static final String KY2_ID = "orig-ky2-abridged-v1";

    private static final String SINGLE = "SINGLE_CHOICE";
    private static final String PRACTICE_KEY = "PRACTICE_KEY";

    private ExamOriginalPapers() {
    }

    /** Inserts any missing original paper. Returns how many were added. */
    public static int seedIfMissing(AppDatabase db) {
        synchronized (SeedLock.LOCK) {
            ExamDao dao = db.examDao();
            Gson gson = new Gson();
            long now = System.currentTimeMillis();
            int added = 0;
            for (ExamDtos.PaperPayload payload : buildAll()) {
                if (dao.paperExists(payload.id)) {
                    continue;
                }
                dao.insertPaper(new ExamPaperEntity(payload.id, payload.systemId, payload.year,
                        payload.month, payload.paperNo, payload.title, payload.sourceType,
                        payload.durationMin, payload.totalScore, gson.toJson(payload), false, now));
                added++;
            }
            return added;
        }
    }

    static List<ExamDtos.PaperPayload> buildAll() {
        return Arrays.asList(cet4(), cet6(), kaoyan1(), kaoyan2());
    }

    // ------------------------------------------------------------------ CET-4

    private static ExamDtos.PaperPayload cet4() {
        String passageA = "Every autumn, hundreds of first-year students at Riverside University "
                + "sign up for the campus volunteering programme. Most expect to spend a few hours "
                + "a week sorting books in the library or guiding visitors at the main gate. What "
                + "they rarely expect is how much the work changes their own habits. A survey of "
                + "320 volunteers found that students who tutored children in nearby primary "
                + "schools became noticeably more organised with their own study schedules. They "
                + "planned ahead, kept simple records of what they had covered, and asked clearer "
                + "questions in class. The effect was strongest among students who stayed at the "
                + "same school for more than one term. Researchers believe the improvement comes "
                + "from a sense of responsibility rather than from the tutoring itself: once a "
                + "child depends on you every Wednesday afternoon, being unprepared stops feeling "
                + "like a minor problem. The organiser now asks new volunteers to commit to a full "
                + "term instead of a single afternoon.";

        String passageB = "Students often trade sleep for study time before an examination, "
                + "assuming that more hours at the desk must mean better results. Research on "
                + "memory suggests the opposite. During deep sleep the brain replays the day's "
                + "experiences and moves fragile new information into more permanent storage. Cut "
                + "that stage short and the material studied last night is far less likely to "
                + "survive until morning. In one experiment, students who learned a list of word "
                + "pairs and then slept for eight hours recalled about a third more pairs than "
                + "those who stayed awake for the same length of time. The difference was not "
                + "caused by motivation or intelligence; the two groups had been matched before "
                + "the study began. Sleep researchers therefore recommend studying in shorter "
                + "blocks spread across several days, with a normal night's sleep after each "
                + "block, rather than one long session the night before.";

        List<ExamDtos.SectionPayload> sections = new ArrayList<>();
        sections.add(section("cet4-vocab", "VOCABULARY", "Part I 词汇与搭配（4 题）", 1, 8, null,
                Arrays.asList(
                        q("cet4-q1", 1, "The company decided to ______ the old booking system with "
                                        + "a newer one.", 5,
                                "replace", "remove", "refuse", "repeat", "A",
                                "replace A with B 是固定搭配，意为“用 B 取代 A”。remove 不与 with 搭配表示替换。"),
                        q("cet4-q2", 2, "Regular exercise can significantly ______ the risk of "
                                        + "heart disease.", 5,
                                "record", "reduce", "refuse", "recover", "B",
                                "reduce the risk 意为“降低风险”，与 significantly 搭配自然；其余三项与 risk 不搭配。"),
                        q("cet4-q3", 3, "He apologized for his ______ behaviour at the meeting.", 5,
                                "rare", "ready", "rude", "rapid", "C",
                                "rude behaviour 指“粗鲁的行为”，与 apologize for 的语境一致。"),
                        q("cet4-q4", 4, "The instructions were so ______ that nobody could follow "
                                        + "them.", 5,
                                "confident", "convenient", "constant", "confusing", "D",
                                "so ... that nobody could follow them 需要一个表示“难以理解”的形容词，confusing 符合。"))));
        sections.add(section("cet4-read-a", "READING", "Part II 阅读理解 Passage A（4 题）", 2, 16,
                passageA,
                Arrays.asList(
                        q("cet4-q5", 5, "What do most new volunteers expect the work to involve?", 5,
                                "Teaching full courses", "Simple tasks for a few hours a week",
                                "Managing the programme budget", "Travelling to other cities", "B",
                                "第一段明确写道 Most expect to spend a few hours a week sorting books ... or guiding visitors。"),
                        q("cet4-q6", 6, "What did the survey find about students who tutored children?", 5,
                                "They studied fewer hours in total",
                                "They became more organised in their own studies",
                                "They changed their major",
                                "They stopped attending classes", "B",
                                "原文 became noticeably more organised with their own study schedules。"),
                        q("cet4-q7", 7, "Among which group was the effect strongest?", 5,
                                "Students who volunteered for a single afternoon",
                                "Students who worked in the library",
                                "Students who stayed more than one term",
                                "Students who were paid for tutoring", "C",
                                "The effect was strongest among students who stayed ... more than one term。"),
                        q("cet4-q8", 8, "Why does the organiser now ask for a full-term commitment?", 5,
                                "Because short visits cost too much",
                                "Because responsibility grows when a child depends on you",
                                "Because the library needs more helpers",
                                "Because the university requires it", "B",
                                "原文把改进归因于 a sense of responsibility：一旦有孩子每周等你，没准备就不再是小事。"))));
        sections.add(section("cet4-read-b", "READING", "Part III 阅读理解 Passage B（4 题）", 3, 16,
                passageB,
                Arrays.asList(
                        q("cet4-q9", 9, "What do students commonly assume before an examination?", 5,
                                "Sleep matters more than study",
                                "More study hours must produce better results",
                                "Memory cannot be improved",
                                "Long sessions are less effective", "B",
                                "首句 assuming that more hours at the desk must mean better results。"),
                        q("cet4-q10", 10, "According to the passage, what happens during deep sleep?", 5,
                                "The brain deletes unimportant memories",
                                "New information is moved into more permanent storage",
                                "The body temperature rises sharply",
                                "Students dream about the examination", "B",
                                "原文 moves fragile new information into more permanent storage。"),
                        q("cet4-q11", 11, "What did the experiment with word pairs show?", 5,
                                "Both groups recalled the same number of pairs",
                                "Students who stayed awake recalled more",
                                "Students who slept recalled about a third more",
                                "Neither group could recall any pair", "C",
                                "slept for eight hours recalled about a third more pairs。"),
                        q("cet4-q12", 12, "What do sleep researchers recommend?", 5,
                                "One long session the night before",
                                "Studying only in the morning",
                                "Shorter blocks over several days with normal sleep",
                                "Giving up sleep before examinations", "C",
                                "末句 recommend studying in shorter blocks spread across several days ... with a normal night's sleep。"))));

        return paper(CET4_ID, "CET4", 2026, 12, 1,
                "CET-4 原创综合练习（缩编 · 12 题）", 45, sections);
    }

    // ------------------------------------------------------------------ CET-6

    private static ExamDtos.PaperPayload cet6() {
        String passageA = "When large employers first allowed staff to work from home, the "
                + "arrangement was treated as a temporary concession. Five years on, it has become "
                + "a design problem. Companies that merely shrank their office space and handed out "
                + "laptops discovered that informal learning had quietly disappeared. New employees "
                + "no longer overheard a colleague solving a difficult case, and nobody picked up "
                + "the small routines that make a team efficient. Some firms responded by requiring "
                + "three fixed days in the office, but attendance alone does not restore those "
                + "moments. More successful employers redesigned the working week around them: "
                + "meetings were compressed into two days so that the remaining time could be used "
                + "for quiet work, and every new hire was paired with an experienced colleague for "
                + "the first three months. The lesson is that flexibility is not simply a matter of "
                + "where people sit; it is a matter of deliberately preserving the interactions that "
                + "used to happen by accident.";

        String passageB = "Urban farming is often praised for shortening the distance between "
                + "field and plate. The argument seems compelling: leafy vegetables grown on a "
                + "rooftop travel a few hundred metres instead of several hundred kilometres, so "
                + "fuel use and spoilage should fall. Life-cycle studies, however, complicate the "
                + "picture. Rooftop plots are usually small, which means they rely on imported soil, "
                + "artificial light in winter and irrigation systems that consume considerable "
                + "energy. Measured per kilogram of produce, these inputs can outweigh the transport "
                + "savings. None of this makes urban farming pointless. Its real benefits are "
                + "educational and social: city residents who grow food waste less of it, and "
                + "neighbourhoods with a shared garden report stronger social ties. The mistake is "
                + "to justify the practice mainly through carbon accounting, where its advantage is "
                + "modest and easily overturned, rather than through the habits it changes.";

        List<ExamDtos.SectionPayload> sections = new ArrayList<>();
        sections.add(section("cet6-vocab", "VOCABULARY", "Part I 词汇与搭配（4 题）", 1, 8, null,
                Arrays.asList(
                        q("cet6-q1", 1, "The new policy is intended to ______ pressure on junior "
                                        + "staff.", 5,
                                "alleviate", "allocate", "alienate", "accelerate", "A",
                                "alleviate pressure 意为“缓解压力”，是六级高频搭配。allocate 指分配资源。"),
                        q("cet6-q2", 2, "The report offers a ______ review of the evidence rather "
                                        + "than a narrow one.", 5,
                                "compulsory", "comprehensive", "competitive", "complicated", "B",
                                "a comprehensive review 意为“全面的综述”，与 rather than a narrow one 形成对比。"),
                        q("cet6-q3", 3, "Some delay in the schedule now seems ______ given the "
                                        + "scale of the project.", 5,
                                "inevitable", "invisible", "incredible", "independent", "A",
                                "seems inevitable 表示“看来不可避免”，与 given the scale 的让步逻辑一致。"),
                        q("cet6-q4", 4, "The proposal proved ______ because it ignored the cost of "
                                        + "maintenance.", 5,
                                "controversial", "contemporary", "controversy", "contradictory", "A",
                                "proved controversial 意为“引起争议”，是形容词作表语的常见结构；controversy 是名词。"))));
        sections.add(section("cet6-read-a", "READING", "Part II 阅读理解 Passage A（4 题）", 2, 16,
                passageA,
                Arrays.asList(
                        q("cet6-q5", 5, "What problem did companies face after shrinking their "
                                        + "offices?", 5,
                                "Rent became more expensive",
                                "Informal learning disappeared",
                                "Employees refused to use laptops",
                                "Meetings became longer", "B",
                                "第二段明确指出 informal learning had quietly disappeared。"),
                        q("cet6-q6", 6, "Why does requiring three fixed office days fall short?", 5,
                                "It is too expensive for employers",
                                "Attendance does not by itself restore informal exchanges",
                                "Employees prefer working at night",
                                "It reduces the number of meetings", "B",
                                "原文 attendance alone does not restore those moments。"),
                        q("cet6-q7", 7, "What did more successful employers do?", 5,
                                "They abolished all meetings",
                                "They compressed meetings and paired new hires with mentors",
                                "They closed their offices completely",
                                "They hired fewer experienced staff", "B",
                                "meetings were compressed into two days ... every new hire was paired with an experienced colleague。"),
                        q("cet6-q8", 8, "What is the author's main point?", 5,
                                "Remote work should be abandoned",
                                "Flexibility requires deliberately preserving informal interaction",
                                "Office design matters less than salaries",
                                "New employees learn best from documents", "B",
                                "末句点明 flexibility ... is a matter of deliberately preserving the interactions that used to happen by accident。"))));
        sections.add(section("cet6-read-b", "READING", "Part III 阅读理解 Passage B（4 题）", 3, 16,
                passageB,
                Arrays.asList(
                        q("cet6-q9", 9, "What is the common argument in favour of urban farming?", 5,
                                "It creates many full-time jobs",
                                "Shorter transport distance should reduce fuel use and spoilage",
                                "It produces food without any energy input",
                                "It replaces rural agriculture entirely", "B",
                                "第一段：旅行距离缩短，so fuel use and spoilage should fall。"),
                        q("cet6-q10", 10, "What do life-cycle studies suggest?", 5,
                                "Rooftop farming always has lower emissions",
                                "Inputs such as soil, light and irrigation can outweigh transport savings",
                                "Urban farms use no irrigation",
                                "Transport is the only relevant factor", "B",
                                "第二段：these inputs can outweigh the transport savings。"),
                        q("cet6-q11", 11, "Which benefits does the author consider genuine?", 5,
                                "Carbon reductions and fuel savings",
                                "Educational and social benefits",
                                "Higher crop yields than farms",
                                "Lower prices for consumers", "B",
                                "Its real benefits are educational and social。"),
                        q("cet6-q12", 12, "What mistake does the author identify?", 5,
                                "Growing food in cities at all",
                                "Justifying urban farming mainly through carbon accounting",
                                "Studying life-cycle emissions",
                                "Sharing gardens with neighbours", "B",
                                "末句：The mistake is to justify the practice mainly through carbon accounting。"))));

        return paper(CET6_ID, "CET6", 2026, 12, 1,
                "CET-6 原创综合练习（缩编 · 12 题）", 50, sections);
    }

    // ------------------------------------------------------------------ 考研英语一

    private static ExamDtos.PaperPayload kaoyan1() {
        String passageA = "The question of who, or what, has written a sentence has rarely mattered "
                + "more. Language models can now produce a competent literature review in the time "
                + "it takes to make coffee, and universities have responded with a patchwork of "
                + "declarations, detection tools and honour codes. Much of this effort rests on a "
                + "dubious premise: that authorship is a property of the sentence itself, waiting to "
                + "be detected. In practice authorship is a claim about responsibility. To be an "
                + "author is to be answerable for what follows if the claim turns out to be wrong, "
                + "which is why a fabricated citation in a thesis is treated far more seriously than "
                + "the same error in a lecture slide. Detection software cannot test for that kind "
                + "of accountability; it can only estimate the probability that a passage resembles "
                + "machine output, and it errs in both directions. A more defensible response is "
                + "procedural rather than technical: require students to submit their notes, their "
                + "drafts and a short account of how the argument developed. Such records do not "
                + "prove innocence, but they make responsibility visible, which is what the degree "
                + "is actually certifying.";

        String passageB = "For two decades psychologists have described a replication crisis "
                + "without fully agreeing on its cause. The standard explanation points to "
                + "publication bias: journals prefer surprising results, so studies that fail to "
                + "find an effect are rarely submitted, and the literature slowly fills with "
                + "overstated claims. That account is plausible but incomplete. A less discussed "
                + "factor is the flexibility available to researchers who genuinely believe their "
                + "hypothesis. When a dataset can be analysed in many defensible ways, the choice "
                + "that yields a significant result feels like judgement rather than bias, and no "
                + "single decision looks improper. The cumulative effect is nonetheless a distorted "
                + "record. Pre-registration, which requires researchers to state their analysis "
                + "plan in advance, addresses precisely this mechanism, and where it has been "
                + "adopted the proportion of significant findings has fallen. That decline is not a "
                + "failure of science; it is evidence that the earlier numbers were partly an "
                + "artefact of freedom.";

        List<ExamDtos.SectionPayload> sections = new ArrayList<>();
        sections.add(section("ky1-vocab", "VOCABULARY", "Part I 词汇与搭配（4 题）", 1, 8, null,
                Arrays.asList(
                        q("ky1-q1", 1, "The new evidence could ______ the conclusion that the two "
                                        + "effects are unrelated.", 5,
                                "undermine", "undertake", "underline", "undergo", "A",
                                "undermine the conclusion 意为“削弱结论”，与 evidence 的论证语境一致。underline 是“强调”。"),
                        q("ky1-q2", 2, "His explanation is ______, but it is not supported by any "
                                        + "data.", 5,
                                "plausible", "plastic", "plain", "plentiful", "A",
                                "plausible 意为“看似合理的”，后半句 but 转折到“没有数据支持”。"),
                        q("ky1-q3", 3, "The reform had a ______ effect on how research is assessed.", 5,
                                "profound", "profoundly", "profitable", "protective", "A",
                                "修饰名词 effect 需要形容词 profound；profoundly 是副词。"),
                        q("ky1-q4", 4, "The claim did not survive close ______.", 5,
                                "scrutiny", "sculpture", "security", "scarcity", "A",
                                "survive close scrutiny 是固定表达，意为“经不起仔细审视”。"))));
        sections.add(section("ky1-read-a", "READING", "Part II 阅读理解 Passage A（4 题）", 2, 18,
                passageA,
                Arrays.asList(
                        q("ky1-q5", 5, "What premise does the author consider dubious?", 5,
                                "That language models are widely used",
                                "That authorship can be detected from the text itself",
                                "That universities should have honour codes",
                                "That literature reviews take time to write", "B",
                                "第二段：rests on a dubious premise: that authorship is a property of the sentence itself, waiting to be detected。"),
                        q("ky1-q6", 6, "Why is a fabricated citation in a thesis treated more seriously?", 5,
                                "Because theses are longer than slides",
                                "Because authorship is a claim about accountability",
                                "Because citations are easy to check",
                                "Because supervisors are stricter", "B",
                                "第三段：authorship is a claim about responsibility ... answerable for what follows。"),
                        q("ky1-q7", 7, "What limitation of detection software is mentioned?", 5,
                                "It is too expensive for universities",
                                "It errs in both directions and cannot test accountability",
                                "It works only for literature reviews",
                                "It requires students' notes", "B",
                                "it can only estimate the probability ... and it errs in both directions。"),
                        q("ky1-q8", 8, "What response does the author find more defensible?", 5,
                                "Stronger detection tools",
                                "Abolishing honour codes",
                                "Requiring notes, drafts and an account of the argument",
                                "Banning language models from campuses", "C",
                                "末段：require students to submit their notes, their drafts and a short account of how the argument developed。"))));
        sections.add(section("ky1-read-b", "READING", "Part III 阅读理解 Passage B（4 题）", 3, 18,
                passageB,
                Arrays.asList(
                        q("ky1-q9", 9, "What is the standard explanation for the replication crisis?", 5,
                                "Researchers lack statistical training",
                                "Journals prefer surprising results, so null findings go unpublished",
                                "Samples are always too small",
                                "Pre-registration is mandatory", "B",
                                "第二段：The standard explanation points to publication bias。"),
                        q("ky1-q10", 10, "Why does the author call that account incomplete?", 5,
                                "Because publication bias does not exist",
                                "Because analytic flexibility distorts results even without bias",
                                "Because journals have changed their policies",
                                "Because replications are too expensive", "B",
                                "第三段引入 researcher flexibility：the choice that yields a significant result feels like judgement rather than bias。"),
                        q("ky1-q11", 11, "What does pre-registration address?", 5,
                                "The cost of running studies",
                                "The flexibility available after seeing the data",
                                "The length of journal articles",
                                "The number of authors per paper", "B",
                                "Pre-registration ... addresses precisely this mechanism。"),
                        q("ky1-q12", 12, "How does the author interpret the fall in significant findings?", 5,
                                "As a failure of science",
                                "As evidence that earlier numbers were partly an artefact of freedom",
                                "As proof that psychology is unscientific",
                                "As a temporary statistical error", "B",
                                "末句：it is evidence that the earlier numbers were partly an artefact of freedom。"))));

        return paper(KY1_ID, "KAOYAN_1", 2026, 12, 1,
                "考研英语（一）原创综合练习（缩编 · 12 题）", 55, sections);
    }

    // ------------------------------------------------------------------ 考研英语二

    private static ExamDtos.PaperPayload kaoyan2() {
        String passageA = "Delivery platforms describe themselves as technology companies that "
                + "connect independent contractors with customers. The description is convenient: "
                + "contractors are paid per task, carry their own costs and can, in principle, "
                + "choose when to work. Yet the freedom is thinner than it appears. Ratings, "
                + "bonuses and the order in which jobs are offered are all set by the platform, and "
                + "a courier who declines too many requests may find that work dries up. Several "
                + "courts have therefore asked a narrower question than \"employee or not\": who "
                + "controls the terms on which the work is allocated? Where the platform answers "
                + "that question, the label in the contract carries little weight. The policy "
                + "consequences are awkward. Extending sick pay and accident insurance raises the "
                + "cost per delivery, which platforms pass on to customers or absorb by shrinking "
                + "the pool of couriers. Designing a third category of worker sounds tidier than it "
                + "is, because someone must decide which of the dozens of rights attached to "
                + "employment should follow the new status.";

        String passageB = "Subscription business models were once the preserve of newspapers and "
                + "gyms. Now they cover software, coffee, razors and pet food, and the reason is "
                + "financial rather than romantic: recurring revenue is predictable, and investors "
                + "pay for predictability. Consumers, however, have a limited attention budget. "
                + "Research on household spending finds that people can name only about half of "
                + "their active subscriptions, and that the average household pays for at least one "
                + "service it has stopped using. Firms exploit this gap deliberately. Free trials "
                + "convert automatically, cancellation is placed several screens deep, and the "
                + "cheapest plan is often withdrawn after the first year. Regulation has begun to "
                + "respond with reminder notices before renewal, which modestly reduce waste but do "
                + "not restore real choice. The deeper issue is that a subscription converts a "
                + "decision made once into a decision that must be made again and again, and most "
                + "households simply do not have the time.";

        List<ExamDtos.SectionPayload> sections = new ArrayList<>();
        sections.add(section("ky2-vocab", "VOCABULARY", "Part I 词汇与搭配（4 题）", 1, 8, null,
                Arrays.asList(
                        q("ky2-q1", 1, "Researchers ______ the rise in costs to higher energy prices.", 5,
                                "attribute", "contribute", "distribute", "substitute", "A",
                                "attribute A to B 意为“把 A 归因于 B”；contribute to 是“促成”，不接双宾语结构。"),
                        q("ky2-q2", 2, "The company agreed to ______ workers for travel expenses.", 5,
                                "compensate", "compose", "compete", "compile", "A",
                                "compensate sb for sth 意为“就某事补偿某人”。"),
                        q("ky2-q3", 3, "It is hard to ______ between the two offers on price alone.", 5,
                                "distinguish", "distract", "disturb", "dismiss", "A",
                                "distinguish between A and B 意为“区分 A 与 B”。"),
                        q("ky2-q4", 4, "The regulator tried to ______ the growth of misleading "
                                        + "advertising.", 5,
                                "restrain", "restore", "reserve", "resemble", "A",
                                "restrain the growth 意为“抑制增长”，与监管语境一致。"))));
        sections.add(section("ky2-read-a", "READING", "Part II 阅读理解 Passage A（4 题）", 2, 18,
                passageA,
                Arrays.asList(
                        q("ky2-q5", 5, "Why is the \"technology company\" description called convenient?", 5,
                                "It reduces the platform's taxes",
                                "It supports the claim that contractors are independent",
                                "It attracts more customers",
                                "It simplifies the app design", "B",
                                "第二段：contractors are paid per task, carry their own costs and can ... choose when to work。"),
                        q("ky2-q6", 6, "What limits contractors' real freedom?", 5,
                                "They cannot use the app abroad",
                                "Ratings, bonuses and job allocation are set by the platform",
                                "They must own a vehicle",
                                "They are paid monthly", "B",
                                "Ratings, bonuses and the order in which jobs are offered are all set by the platform。"),
                        q("ky2-q7", 7, "What question have several courts focused on?", 5,
                                "How much tax the platform pays",
                                "Who controls the terms on which work is allocated",
                                "Whether couriers can refuse any request",
                                "How many hours a courier may work", "B",
                                "who controls the terms on which the work is allocated。"),
                        q("ky2-q8", 8, "Why is a third worker category difficult?", 5,
                                "Courts have rejected the idea",
                                "Someone must decide which employment rights should apply",
                                "Contractors oppose any insurance",
                                "It would raise subscription prices", "B",
                                "末段：someone must decide which of the dozens of rights ... should follow the new status。"))));
        sections.add(section("ky2-read-b", "READING", "Part III 阅读理解 Passage B（4 题）", 3, 18,
                passageB,
                Arrays.asList(
                        q("ky2-q9", 9, "Why do firms prefer subscription models?", 5,
                                "They reduce production costs",
                                "Recurring revenue is predictable and investors reward it",
                                "Customers asked for them",
                                "They avoid all regulation", "B",
                                "recurring revenue is predictable, and investors pay for predictability。"),
                        q("ky2-q10", 10, "What does household research show?", 5,
                                "Households cancel subscriptions quickly",
                                "People can name only about half of their active subscriptions",
                                "Most households share accounts",
                                "Subscriptions are cheaper than one-off purchases", "B",
                                "people can name only about half of their active subscriptions。"),
                        q("ky2-q11", 11, "Which practice is cited as deliberate exploitation?", 5,
                                "Sending renewal reminders",
                                "Automatic conversion of free trials and buried cancellation",
                                "Offering annual discounts",
                                "Publishing full price lists", "B",
                                "Free trials convert automatically, cancellation is placed several screens deep。"),
                        q("ky2-q12", 12, "What does the author see as the deeper issue?", 5,
                                "That subscriptions are too cheap",
                                "That a one-off decision must be revisited repeatedly",
                                "That regulators act too quickly",
                                "That investors avoid predictable revenue", "B",
                                "末句：a subscription converts a decision made once into a decision that must be made again and again。"))));

        return paper(KY2_ID, "KAOYAN_2", 2026, 12, 1,
                "考研英语（二）原创综合练习（缩编 · 12 题）", 55, sections);
    }

    // ------------------------------------------------------------------ helpers

    private static ExamDtos.PaperPayload paper(String id, String systemId, int year, int month,
                                               int paperNo, String title, int durationMin,
                                               List<ExamDtos.SectionPayload> sections) {
        ExamDtos.PaperPayload payload = new ExamDtos.PaperPayload();
        payload.id = id;
        payload.systemId = systemId;
        payload.year = year;
        payload.month = month;
        payload.paperNo = paperNo;
        payload.title = title;
        payload.sourceType = "ORIGINAL_MOCK";
        payload.durationMin = durationMin;
        double total = 0;
        for (ExamDtos.SectionPayload section : sections) {
            for (ExamDtos.QuestionPayload question : section.questions) {
                total += question.score;
            }
        }
        payload.totalScore = total;
        payload.sections = sections;
        return payload;
    }

    private static ExamDtos.SectionPayload section(String id, String type, String title, int order,
                                                   int minutes, String passage,
                                                   List<ExamDtos.QuestionPayload> questions) {
        ExamDtos.SectionPayload section = new ExamDtos.SectionPayload();
        section.id = id;
        section.sectionType = type;
        section.title = title;
        section.sectionOrder = order;
        section.timeLimitMin = minutes;
        section.passageText = passage;
        section.questions = questions;
        return section;
    }

    private static ExamDtos.QuestionPayload q(String id, int number, String stem, double score,
                                              String optionA, String optionB, String optionC,
                                              String optionD, String answer, String analysis) {
        ExamDtos.QuestionPayload question = new ExamDtos.QuestionPayload();
        question.id = id;
        question.questionNo = number;
        question.questionType = SINGLE;
        question.stem = stem;
        question.score = score;
        question.options = Collections.unmodifiableList(Arrays.asList(
                "A. " + optionA, "B. " + optionB, "C. " + optionC, "D. " + optionD));
        question.correctAnswer = answer;
        question.answerStatus = PRACTICE_KEY;
        question.officialAnalysis = analysis;
        return question;
    }
}
