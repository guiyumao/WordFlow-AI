package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.myapp.myapplication.core.plan.PlanGenerator;
import com.myapp.myapplication.core.plan.PlanInput;
import com.myapp.myapplication.core.plan.StudyTaskType;

import org.junit.Test;

import java.time.LocalDate;
import java.util.List;

/**
 * Behavioural tests for the deterministic planner. Everything here runs on the JVM without a
 * database, which is the point: the plan logic must be verifiable offline.
 */
public class PlanGeneratorTest {

    private static PlanInput base() {
        PlanInput input = new PlanInput();
        input.dateKey = "2026-12-09";
        input.examSystem = "CET4";
        input.dailyMinutes = 30;
        input.dailyNewTarget = 20;
        input.dailyReviewTarget = 100;
        input.dueBacklog = 0;
        input.newWordsAvailable = 500;
        input.paperCount = 4;
        input.aiConfigured = false;
        return input;
    }

    private static PlanGenerator.PlannedTask find(PlanGenerator.Plan plan, StudyTaskType type) {
        for (PlanGenerator.PlannedTask task : plan.tasks) {
            if (task.type == type) {
                return task;
            }
        }
        return null;
    }

    @Test
    public void dueReviewsComeFirstAndAreCappedByTheDailyTarget() {
        PlanInput input = base();
        input.dueBacklog = 40;

        PlanGenerator.Plan plan = PlanGenerator.generate(input);

        assertEquals(StudyTaskType.DUE_REVIEW, plan.tasks.get(0).type);
        assertEquals(40, plan.tasks.get(0).targetCount);
        assertEquals(40, plan.dueBacklog);
        assertNotNull(find(plan, StudyTaskType.NEW_WORDS));
    }

    @Test
    public void reviewAllowanceIsReducedByWhatWasAlreadyRatedToday() {
        PlanInput input = base();
        input.dueBacklog = 60;
        input.reviewsDoneToday = 55;

        PlanGenerator.Plan plan = PlanGenerator.generate(input);

        PlanGenerator.PlannedTask review = find(plan, StudyTaskType.DUE_REVIEW);
        assertNotNull(review);
        assertEquals(45, review.targetCount);
    }

    @Test
    public void backlogPressureHalvesNewWordsAndSaysSo() {
        PlanInput input = base();
        input.dailyMinutes = 120;
        input.dueBacklog = 400;
        input.newWordsAvailable = 500;

        PlanGenerator.Plan plan = PlanGenerator.generate(input);

        PlanGenerator.PlannedTask newTask = find(plan, StudyTaskType.NEW_WORDS);
        assertNotNull(newTask);
        assertEquals(10, newTask.targetCount);
        assertNotNull(plan.adjustReason);
        assertTrue(plan.adjustReason.contains("复习积压"));
        assertTrue(plan.adjustReason.contains("降到 10"));
    }

    @Test
    public void tightBudgetDropsNewWordsAndExplainsIt() {
        PlanInput input = base();
        input.dailyMinutes = 30;
        input.dueBacklog = 400;

        PlanGenerator.Plan plan = PlanGenerator.generate(input);

        assertNull("a 30 minute day belongs to the backlog", find(plan, StudyTaskType.NEW_WORDS));
        assertTrue(plan.adjustReason.contains("只够清复习"));
    }

    @Test
    public void noAvailableNewWordsProducesNoNewWordTask() {
        PlanInput input = base();
        input.newWordsAvailable = 0;

        PlanGenerator.Plan plan = PlanGenerator.generate(input);

        assertNull(find(plan, StudyTaskType.NEW_WORDS));
        assertTrue(plan.adjustReason.contains("导入词库"));
    }

    @Test
    public void emptyLibraryStillExplainsWhatToDo() {
        PlanInput input = base();
        input.newWordsAvailable = 0;
        input.paperCount = 0;
        input.dueBacklog = 0;

        PlanGenerator.Plan plan = PlanGenerator.generate(input);

        // No content task may be invented when there is no content …
        assertNull(find(plan, StudyTaskType.NEW_WORDS));
        assertNull(find(plan, StudyTaskType.DUE_REVIEW));
        assertNull(find(plan, StudyTaskType.READING));
        assertNull(find(plan, StudyTaskType.MOCK_EXAM));
        // … but the empty state must still tell the user what to do.
        assertNotNull(plan.adjustReason);
        assertTrue(plan.adjustReason.contains("导入词库"));
    }

    @Test
    public void mockExamIsScheduledOnlyWhenTheExamIsClose() {
        PlanInput soon = base();
        soon.examDate = LocalDate.parse("2026-12-09").plusDays(20).toString();
        assertNotNull(find(PlanGenerator.generate(soon), StudyTaskType.MOCK_EXAM));

        PlanInput far = base();
        far.examDate = LocalDate.parse("2026-12-09").plusDays(200).toString();
        assertNull(find(PlanGenerator.generate(far), StudyTaskType.MOCK_EXAM));
    }

    @Test
    public void weakWordsAndWrongQuestionsBecomeTasks() {
        PlanInput input = base();
        input.dueBacklog = 0;
        input.dailyMinutes = 60;
        input.weakWordCount = 12;
        input.wrongQuestionCount = 3;

        PlanGenerator.Plan plan = PlanGenerator.generate(input);

        assertNotNull(find(plan, StudyTaskType.WEAK_WORDS));
        assertNotNull(find(plan, StudyTaskType.WRONG_QUESTIONS));
    }

    @Test
    public void speakingIsOnlyNudgedWhenSilentForAWeek() {
        PlanInput silent = base();
        silent.dailyMinutes = 60;
        silent.speakingPracticesLast7Days = 0;
        assertNotNull(find(PlanGenerator.generate(silent), StudyTaskType.SPEAKING));

        PlanInput active = base();
        active.dailyMinutes = 60;
        active.speakingPracticesLast7Days = 3;
        assertNull(find(PlanGenerator.generate(active), StudyTaskType.SPEAKING));
    }

    @Test
    public void plannedMinutesNeverExceedTheDailyBudget() {
        PlanInput input = base();
        input.dailyMinutes = 20;
        input.dueBacklog = 90;
        input.weakWordCount = 40;
        input.wrongQuestionCount = 8;
        input.speakingPracticesLast7Days = 0;

        PlanGenerator.Plan plan = PlanGenerator.generate(input);

        int total = 0;
        for (PlanGenerator.PlannedTask task : plan.tasks) {
            total += task.estMinutes;
        }
        assertTrue("planned " + total + "m over budget " + input.dailyMinutes,
                total <= input.dailyMinutes);
        assertTrue(plan.tasks.size() <= PlanGenerator.MAX_TASKS);
    }

    @Test
    public void repeatedGenerationIsByteForByteStable() {
        PlanInput input = base();
        input.dueBacklog = 33;
        input.weakWordCount = 7;
        input.wrongQuestionCount = 2;
        input.examDate = "2026-12-20";

        PlanGenerator.Plan first = PlanGenerator.generate(input);
        PlanGenerator.Plan second = PlanGenerator.generate(input);

        assertEquals(first.tasks.size(), second.tasks.size());
        for (int i = 0; i < first.tasks.size(); i++) {
            assertEquals(first.tasks.get(i).type, second.tasks.get(i).type);
            assertEquals(first.tasks.get(i).targetCount, second.tasks.get(i).targetCount);
            assertEquals(first.tasks.get(i).estMinutes, second.tasks.get(i).estMinutes);
        }
        assertEquals(first.adjustReason, second.adjustReason);
    }

    @Test
    public void tasksAreOrderedByPriorityNotInsertion() {
        PlanInput input = base();
        input.dueBacklog = 30;
        input.weakWordCount = 5;
        input.wrongQuestionCount = 3;
        input.dailyMinutes = 90;

        List<PlanGenerator.PlannedTask> tasks = PlanGenerator.generate(input).tasks;
        for (int i = 1; i < tasks.size(); i++) {
            assertTrue("priority order broken at " + i,
                    tasks.get(i - 1).priority >= tasks.get(i).priority);
        }
    }

    @Test
    public void malformedExamDateDoesNotCrashOrFabricateUrgency() {
        PlanInput input = base();
        input.examDate = "not-a-date";

        PlanGenerator.Plan plan = PlanGenerator.generate(input);

        assertNull(find(plan, StudyTaskType.MOCK_EXAM));
        assertFalse(plan.adjustReason != null && plan.adjustReason.contains("距考试"));
    }

    @Test
    public void writingIsOnlySuggestedWhenAiIsActuallyConfigured() {
        PlanInput without = base();
        without.dailyMinutes = 120;
        without.paperCount = 0;
        assertNull(find(PlanGenerator.generate(without), StudyTaskType.WRITING));

        PlanInput with = base();
        with.dailyMinutes = 120;
        with.paperCount = 0;
        with.aiConfigured = true;
        assertNotNull(find(PlanGenerator.generate(with), StudyTaskType.WRITING));
    }

    @Test
    public void aiDialogueDrillIsOfferedUntilItHappens() {
        PlanInput input = base();
        input.dailyMinutes = 120;
        input.paperCount = 0;
        input.aiConfigured = true;

        PlanGenerator.PlannedTask drill =
                find(PlanGenerator.generate(input), StudyTaskType.AI_DRILL);
        assertNotNull("a configured model with no recent dialogue earns a drill", drill);
        assertEquals(3, drill.targetCount);

        input.aiDialoguesLast7Days = 1;
        assertNull("one dialogue this week is enough, no nagging",
                find(PlanGenerator.generate(input), StudyTaskType.AI_DRILL));
    }

    @Test
    public void aiDialogueDrillRequiresAWorkingModel() {
        PlanInput input = base();
        input.dailyMinutes = 120;
        input.paperCount = 0;
        input.aiConfigured = false;
        input.aiDialoguesLast7Days = 0;
        // Without a model the drill would be a canned sample; offering it as study would be a lie.
        assertNull(find(PlanGenerator.generate(input), StudyTaskType.AI_DRILL));
    }

    @Test
    public void aiDialogueDrillYieldsToTheTimeBudget() {
        PlanInput input = base();
        input.dailyMinutes = 15;
        input.paperCount = 0;
        input.aiConfigured = true;
        input.dueBacklog = 40;
        assertNull("a 15-minute day cannot fit an AI dialogue",
                find(PlanGenerator.generate(input), StudyTaskType.AI_DRILL));
    }
}
