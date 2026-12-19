package com.myapp.myapplication.core.plan;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 首页目标分母口径：分母必须等于当天真实可做量，而不是学习计划上限。 */
public class DailyGoalTest {

    @Test
    public void screenshotCaseWithoutDueReviewsShrinksToTheRealWorkload() {
        // 截图 31-goal-custom-7-33：计划 5 新词 / 35 复习，但当天 0 个到期复习。
        // 旧口径给出 0 / 40；真实任务只有 5 个新词。
        DailyGoal goal = DailyGoal.of(5, 35, 0, 5, 0, 0);
        assertEquals(0, goal.done());
        assertEquals(5, goal.target());
        assertEquals(0, goal.percent());
        assertFalse(goal.empty());
        assertEquals(5, goal.newTarget);
        assertEquals(0, goal.reviewTarget);
    }

    @Test
    public void fullQuotaKeepsThePlanCeiling() {
        DailyGoal goal = DailyGoal.of(20, 100, 0, 20, 0, 100);
        assertEquals(120, goal.target());
    }

    @Test
    public void partialProgressCountsDonePlusRemaining() {
        DailyGoal goal = DailyGoal.of(20, 100, 3, 2, 10, 25);
        assertEquals(13, goal.done());
        assertEquals(5, goal.newTarget);
        assertEquals(35, goal.reviewTarget);
        assertEquals(40, goal.target());
        assertEquals(33, goal.percent());
    }

    @Test
    public void overdueBacklogNeverExceedsTheDailyReviewLimit() {
        // 积压 300 个到期词，计划只允许 100：分母仍是 100。
        DailyGoal goal = DailyGoal.of(20, 100, 0, 20, 0, 100);
        assertEquals(100, goal.reviewTarget);
    }

    @Test
    public void nothingToDoTodayIsEmptyInsteadOfZeroOverZero() {
        DailyGoal goal = DailyGoal.of(20, 100, 0, 0, 0, 0);
        assertTrue(goal.empty());
        assertEquals(0, goal.target());
        assertEquals(0, goal.percent());
    }

    @Test
    public void finishedDayReachesOneHundredPercent() {
        DailyGoal goal = DailyGoal.of(5, 35, 5, 0, 35, 0);
        assertEquals(40, goal.done());
        assertEquals(40, goal.target());
        assertEquals(100, goal.percent());
    }

    @Test
    public void doneIsClampedToItsOwnTarget() {
        // 用户把计划调小以后，已完成数不能超过新上限：9 个新词只计 2 个。
        DailyGoal goal = DailyGoal.of(2, 5, 9, 0, 9, 0);
        assertEquals(2, goal.newDone);
        assertEquals(5, goal.reviewDone);
        assertEquals(7, goal.done());
        assertEquals(7, goal.target());
        assertEquals(100, goal.percent());
    }

    @Test
    public void negativeInputsAreTreatedAsZero() {
        DailyGoal goal = DailyGoal.of(-5, -1, -3, -9, -2, -4);
        assertTrue(goal.empty());
        assertEquals(0, goal.done());
    }
}
