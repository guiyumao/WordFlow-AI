package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import static org.junit.Assert.assertTrue;

import com.myapp.myapplication.core.diagnosis.DiagnosisEngine;
import com.myapp.myapplication.core.diagnosis.DiagnosisInput;
import com.myapp.myapplication.core.plan.StudyTaskType;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * The diagnosis must be honest before it is interesting. Every rule here is gated on enough data,
 * and these tests fail loudly if a threshold is loosened without the message changing with it.
 */
public class DiagnosisEngineTest {

    /** Baseline that satisfies every guard and therefore produces no finding at all. */
    private static DiagnosisInput healthy() {
        DiagnosisInput input = new DiagnosisInput();
        input.formalEventCount = 100;
        input.learnedWords = 100;
        input.lapseCount = 0;
        input.reviewCount = 200;
        input.dueBacklog = 10;
        input.dailyReviewTarget = 100;
        input.wrongQuestionCount = 0;
        input.examAttempts = 1;
        input.speakingEventsLast7Days = 5;
        input.writingEventsLast7Days = 2;
        input.planTasksDone = 10;
        input.planTasksTotal = 10;
        input.planDays = 5;
        input.daysSinceLastEvent = 0;
        return input;
    }

    private static List<String> codes(List<DiagnosisEngine.Finding> findings) {
        List<String> codes = new ArrayList<>();
        for (DiagnosisEngine.Finding finding : findings) {
            codes.add(finding.code);
        }
        return codes;
    }

    private static boolean has(List<DiagnosisEngine.Finding> findings, String code) {
        return codes(findings).contains(code);
    }

    @Test
    public void healthyLearnerProducesNoFinding() {
        assertTrue(DiagnosisEngine.evaluate(healthy()).isEmpty());
    }

    @Test
    public void tooFewEventsReportsOnlyTheSampleWarning() {
        DiagnosisInput input = healthy();
        input.formalEventCount = DiagnosisEngine.Thresholds.MIN_FORMAL_EVENTS - 1;
        // Even with alarming numbers, a 19-event history cannot support a conclusion.
        input.dueBacklog = 9999;
        input.learnedWords = 40;
        input.lapseCount = 40;
        input.speakingEventsLast7Days = 0;
        input.wrongQuestionCount = 50;

        List<DiagnosisEngine.Finding> findings = DiagnosisEngine.evaluate(input);
        assertEquals(1, findings.size());
        assertEquals("SAMPLE_LOW", findings.get(0).code);
        assertEquals(DiagnosisEngine.Severity.INFO, findings.get(0).severity);
        assertEquals(19, findings.get(0).sampleSize);
        assertTrue(DiagnosisEngine.isSampleInsufficient(input));
    }

    @Test
    public void exactlyAtTheGateNormalRulesApply() {
        DiagnosisInput input = healthy();
        input.formalEventCount = DiagnosisEngine.Thresholds.MIN_FORMAL_EVENTS;
        input.wrongQuestionCount = 5;
        assertFalse(DiagnosisEngine.isSampleInsufficient(input));
        assertTrue(has(DiagnosisEngine.evaluate(input), "WRONG_CLUSTER"));
    }

    @Test
    public void highLapseRatioTriggersVocabularyRepair() {
        DiagnosisInput input = healthy();
        input.learnedWords = 40;
        input.lapseCount = 10; // exactly 25%
        List<DiagnosisEngine.Finding> findings = DiagnosisEngine.evaluate(input);
        assertTrue(has(findings, "VOCAB_LEAK"));
        DiagnosisEngine.Finding leak = findings.get(0);
        assertEquals(DiagnosisEngine.Severity.HIGH, leak.severity);
        assertEquals(StudyTaskType.WEAK_WORDS, leak.suggests);
        assertEquals(40, leak.sampleSize);
    }

    @Test
    public void smallLearnedPoolSuppressesLapseConclusion() {
        DiagnosisInput input = healthy();
        input.learnedWords = DiagnosisEngine.Thresholds.MIN_LEARNED_FOR_LAPSE - 1;
        input.lapseCount = 19; // ratio ~1.0 but the pool is too small to mean anything
        assertFalse(has(DiagnosisEngine.evaluate(input), "VOCAB_LEAK"));
    }

    @Test
    public void backlogMustExceedDoubleTheDailyTarget() {
        DiagnosisInput atLimit = healthy();
        atLimit.dailyReviewTarget = 100;
        atLimit.dueBacklog = 200;
        assertFalse(has(DiagnosisEngine.evaluate(atLimit), "REVIEW_BACKLOG"));

        DiagnosisInput over = healthy();
        over.dailyReviewTarget = 100;
        over.dueBacklog = 201;
        List<DiagnosisEngine.Finding> findings = DiagnosisEngine.evaluate(over);
        assertTrue(has(findings, "REVIEW_BACKLOG"));
        assertEquals(StudyTaskType.DUE_REVIEW, findings.get(0).suggests);
    }

    @Test
    public void backlogRuleNeedsAPositiveTarget() {
        DiagnosisInput input = healthy();
        input.dailyReviewTarget = 0;
        input.dueBacklog = 5000;
        assertFalse(has(DiagnosisEngine.evaluate(input), "REVIEW_BACKLOG"));
    }

    @Test
    public void planOverloadNeedsEnoughPlanDays() {
        DiagnosisInput tooFewDays = healthy();
        tooFewDays.planDays = DiagnosisEngine.Thresholds.MIN_PLAN_DAYS - 1;
        tooFewDays.planTasksDone = 0;
        tooFewDays.planTasksTotal = 20;
        assertFalse(has(DiagnosisEngine.evaluate(tooFewDays), "PLAN_OVERLOAD"));

        DiagnosisInput enough = healthy();
        enough.planDays = DiagnosisEngine.Thresholds.MIN_PLAN_DAYS;
        enough.planTasksDone = 1;
        enough.planTasksTotal = 10;
        assertTrue(has(DiagnosisEngine.evaluate(enough), "PLAN_OVERLOAD"));
    }

    @Test
    public void wrongQuestionClusterStartsAtFive() {
        DiagnosisInput four = healthy();
        four.wrongQuestionCount = 4;
        assertFalse(has(DiagnosisEngine.evaluate(four), "WRONG_CLUSTER"));

        DiagnosisInput five = healthy();
        five.wrongQuestionCount = 5;
        assertTrue(has(DiagnosisEngine.evaluate(five), "WRONG_CLUSTER"));
    }

    @Test
    public void speakingGoesFromStaleToThinToSilent() {
        DiagnosisInput stale = healthy();
        stale.speakingEventsLast7Days = 0;
        stale.daysSinceLastEvent = 9;
        List<DiagnosisEngine.Finding> staleFindings = DiagnosisEngine.evaluate(stale);
        assertTrue(has(staleFindings, "SPEAKING_STALE"));
        assertFalse(has(staleFindings, "SPEAKING_THIN"));

        DiagnosisInput thin = healthy();
        thin.speakingEventsLast7Days = 2;
        List<DiagnosisEngine.Finding> thinFindings = DiagnosisEngine.evaluate(thin);
        assertTrue(has(thinFindings, "SPEAKING_THIN"));
        assertFalse(has(thinFindings, "SPEAKING_STALE"));

        DiagnosisInput enough = healthy();
        enough.speakingEventsLast7Days = 5;
        List<DiagnosisEngine.Finding> none = DiagnosisEngine.evaluate(enough);
        assertFalse(has(none, "SPEAKING_THIN"));
        assertFalse(has(none, "SPEAKING_STALE"));
    }

    @Test
    public void noExamAttemptIsReportedWithoutClaimingWeakness() {
        DiagnosisInput input = healthy();
        input.examAttempts = 0;
        List<DiagnosisEngine.Finding> findings = DiagnosisEngine.evaluate(input);
        assertTrue(has(findings, "EXAM_NONE"));
        assertEquals(0, findings.get(0).sampleSize);
        assertEquals(StudyTaskType.MOCK_EXAM, findings.get(0).suggests);
    }

    @Test
    public void inactivityIsReportedAfterThreeDays() {
        DiagnosisInput twoDays = healthy();
        twoDays.daysSinceLastEvent = 2;
        assertFalse(has(DiagnosisEngine.evaluate(twoDays), "INACTIVE"));

        DiagnosisInput threeDays = healthy();
        threeDays.daysSinceLastEvent = 3;
        assertTrue(has(DiagnosisEngine.evaluate(threeDays), "INACTIVE"));
    }

    @Test
    public void findingsAreSortedBySeverityThenCode() {
        DiagnosisInput input = healthy();
        input.learnedWords = 40;
        input.lapseCount = 20;      // HIGH  -> VOCAB_LEAK
        input.planDays = 5;
        input.planTasksDone = 0;    // MEDIUM -> PLAN_OVERLOAD
        input.planTasksTotal = 10;
        input.wrongQuestionCount = 8; // MEDIUM -> WRONG_CLUSTER
        input.speakingEventsLast7Days = 0; // LOW -> SPEAKING_STALE

        List<String> codes = codes(DiagnosisEngine.evaluate(input));
        assertEquals("VOCAB_LEAK", codes.get(0));
        assertEquals("PLAN_OVERLOAD", codes.get(1));
        assertEquals("WRONG_CLUSTER", codes.get(2));
        assertEquals("SPEAKING_STALE", codes.get(3));
    }

    @Test
    public void nullInputIsTolerated() {
        assertTrue(DiagnosisEngine.evaluate(null).isEmpty());
    }
}
