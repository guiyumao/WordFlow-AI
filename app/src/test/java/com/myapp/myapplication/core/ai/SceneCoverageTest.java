package com.myapp.myapplication.core.ai;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Guards the 17 situations the acceptance brief asks the AI scene matcher to cover.
 * A miss here means the learner sees no picture at all, so every row is asserted.
 */
public class SceneCoverageTest {

    private static MemoryLesson card(String phrase, String scene, String en, String zh) {
        MemoryLesson card = new MemoryLesson();
        card.source = "ai";
        card.phrase = phrase;
        card.target = phrase;
        card.meaning = "测试释义";
        card.scene = scene;
        card.first = en;
        card.firstZh = zh;
        card.second = "They talked about the plan again on Friday.";
        card.secondZh = "周五他们又讨论了这个计划。";
        card.tip = "测试提示";
        return card;
    }

    private static int frame(String scene, String en, String zh) {
        return LessonArt.frame(card("come up with", scene, en, zh), false);
    }

    @Test public void requiredSituationsResolveToAPicture() {
        assertEquals(0, frame("校园生活", "The dorm meeting ran late because we argued about the noise.",
                "宿舍会议开到很晚，因为我们为噪音争执不下。"));
        assertEquals(14, frame("实习面试", "The intern opened her inbox and found the interview schedule.",
                "实习生打开收件箱，看到了面试安排。"));
        assertEquals(13, frame("机场改签", "Our flight was cancelled, so we asked for a flexible itinerary.",
                "航班取消了，所以我们申请了灵活的行程。"));
        assertEquals(7, frame("餐厅点餐", "The chef sent out a free bowl of soup while we waited.",
                "我们等餐时，厨师免费送了一碗汤。"));
        assertEquals(54, frame("图书馆学习", "She booked a seat in the library to finish her essay.",
                "她在图书馆订了座位来完成论文。"));
        assertEquals(3, frame("宿舍生活", "The landlord fixed the heating before the exam week.",
                "房东在考试周前修好了暖气。"));
        assertEquals(18, frame("编程开发", "The server crashed again, so we kept coding until midnight.",
                "服务器又崩了，我们一直写代码到半夜。"));
        assertEquals(12, frame("毕业答辩", "He clicked to the last slide of his graduation defence.",
                "他点到毕业答辩的最后一页幻灯片。"));
        assertEquals(57, frame("公司会议", "The manager asked the team to address the issue before Friday.",
                "经理要求团队在周五前解决这个问题。"));
        assertEquals(57, frame("商务谈判", "Both sides finally reached a compromise on the price.",
                "双方最终在价格上达成了妥协。"));
        assertEquals(43, frame("医院挂号", "The nurse at the hospital desk asked for my medical record.",
                "医院前台的女护士要我的病历。"));
        assertEquals(59, frame("出国旅行", "My visa arrived two days before the trip.",
                "签证在出发前两天到了。"));
        assertEquals(37, frame("购物退款", "The shop agreed to a refund once I showed the receipt.",
                "我出示收据后，商店同意退款。"));
        assertEquals(23, frame("体育比赛", "The soccer team scored in the last minute of the match.",
                "足球队在比赛最后一分钟进球。"));
        assertEquals(27, frame("音乐排练", "The band practised the same chorus for an hour.",
                "乐队把同一段副歌练了一个小时。"));
        assertEquals(28, frame("日常交流", "We had dinner together and talked about the plan.",
                "我们一起吃晚饭，聊了聊这个计划。"));
    }

    @Test public void englishOnlyMeetingAndNegotiationStillGetAPicture() {
        assertEquals(57, frame("公司会议", "The meeting ran long and the manager took notes.", ""));
        assertEquals(57, frame("商务谈判", "We reached a compromise after the negotiation.", ""));
    }

    @Test public void unknownSituationDegradesToNoPictureInsteadOfAGuess() {
        assertEquals(-1, frame("未收录的新场景",
                "The submarine mechanic repaired the sonar array at dawn.",
                "潜艇机械师在黎明修好了声呐阵列。"));
    }

    @Test public void meetingDoesNotStealTheSeminarOrInterviewPicture() {
        assertTrue(frame("研讨会", "She presented at the seminar on Monday.", "她在周一的研讨会上做了报告。") == 21);
        assertEquals(62, frame("求职面试", "He waited outside for the job interview.", "他在外面等候求职面试。"));
    }
}