package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.myapp.myapplication.core.exam.ExamSourceType;

import org.junit.Test;

/**
 * The provenance enum is the only thing standing between a guessed answer and a learner who
 * believes it is official. These tests pin that contract.
 */
public class ExamSourceTypeTest {

    @Test
    public void legacyOfficialClaimMapsToVerifiedOfficial() {
        assertEquals(ExamSourceType.VERIFIED_OFFICIAL,
                ExamSourceType.fromStored("OFFICIAL_PAST_PAPER"));
        assertEquals(ExamSourceType.VERIFIED_OFFICIAL,
                ExamSourceType.fromStored("VERIFIED_OFFICIAL"));
    }

    @Test
    public void legacyAiPracticeMapsToStructuralDemo() {
        assertEquals(ExamSourceType.STRUCTURAL_DEMO, ExamSourceType.fromStored("AI_PRACTICE"));
        assertEquals(ExamSourceType.STRUCTURAL_DEMO, ExamSourceType.fromStored("STRUCTURAL_DEMO"));
    }

    @Test
    public void unknownOrMissingSourceNeverBecomesOfficial() {
        // A corrupt or absent column must degrade to the weakest claim, never upgrade.
        assertEquals(ExamSourceType.STRUCTURAL_DEMO, ExamSourceType.fromStored(null));
        assertEquals(ExamSourceType.STRUCTURAL_DEMO, ExamSourceType.fromStored(""));
        assertEquals(ExamSourceType.STRUCTURAL_DEMO, ExamSourceType.fromStored("SOMETHING_ELSE"));
    }

    @Test
    public void storedValueIsTrimmedBeforeMapping() {
        assertEquals(ExamSourceType.ORIGINAL_MOCK, ExamSourceType.fromStored("  ORIGINAL_MOCK  "));
    }

    @Test
    public void onlyVerifiedOfficialMayClaimVerifiedAnswers() {
        assertTrue(ExamSourceType.VERIFIED_OFFICIAL.allowsVerifiedAnswers());
        for (ExamSourceType type : ExamSourceType.values()) {
            if (type == ExamSourceType.VERIFIED_OFFICIAL) {
                continue;
            }
            assertFalse(type.name() + " must not claim verified answers",
                    type.allowsVerifiedAnswers());
        }
    }

    @Test
    public void aiGeneratedHasNoPracticeKey() {
        assertFalse(ExamSourceType.AI_GENERATED.allowsPracticeKey());
    }

    @Test
    public void structuralDemoKeepsPracticeKeySoBuiltInSamplesStayScoreable() {
        // Excluding the demo would leave the seeded sample papers with no answer status, and every
        // submission would score 0. The label is still "练习参考答案", not an official key.
        assertTrue(ExamSourceType.STRUCTURAL_DEMO.allowsPracticeKey());
        assertFalse(ExamSourceType.STRUCTURAL_DEMO.allowsVerifiedAnswers());
        assertTrue(ExamSourceType.ORIGINAL_MOCK.allowsPracticeKey());
        assertTrue(ExamSourceType.OPEN_LICENSED.allowsPracticeKey());
        assertTrue(ExamSourceType.USER_IMPORTED.allowsPracticeKey());
    }

    @Test
    public void labelsAreUserFacingChinese() {
        assertEquals("官方真题", ExamSourceType.VERIFIED_OFFICIAL.label);
        assertEquals("原创模拟练习", ExamSourceType.ORIGINAL_MOCK.label);
        assertEquals(ExamSourceType.ORIGINAL_MOCK.name(), ExamSourceType.ORIGINAL_MOCK.stored());
    }
}
