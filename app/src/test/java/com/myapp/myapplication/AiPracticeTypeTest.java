package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.myapp.myapplication.core.ai.AiPracticeType;
import com.myapp.myapplication.core.plan.StudyTaskType;
import com.myapp.myapplication.data.local.entity.StudyEventEntity;

import org.junit.Test;

/**
 * An AI practice that records the wrong event type silently corrupts the diagnosis, so the mapping
 * is pinned here rather than left to each call site.
 */
public class AiPracticeTypeTest {

    @Test
    public void everyModuleHasADistinctEventType() {
        java.util.Set<String> events = new java.util.HashSet<>();
        java.util.Set<String> modules = new java.util.HashSet<>();
        for (AiPracticeType type : AiPracticeType.values()) {
            assertTrue("duplicate module " + type.module, modules.add(type.module));
            assertTrue("duplicate event type " + type.eventType, events.add(type.eventType));
        }
    }

    @Test
    public void dialogueIsItsOwnEventNotASpeakingOrWordReview() {
        AiPracticeType dialogue = AiPracticeType.fromModule("dialogue");
        assertEquals(StudyEventEntity.TYPE_AI_DIALOGUE, dialogue.eventType);
        assertTrue(dialogue.eventType.equals(StudyEventEntity.TYPE_AI_DIALOGUE));
        // Recording a dialogue turn as WORD_REVIEW is exactly the bug that made three spoken turns
        // look like three vocabulary reviews.
        assertFalse(StudyEventEntity.TYPE_WORD_REVIEW.equals(dialogue.eventType));
        assertFalse(StudyEventEntity.TYPE_SPEAKING.equals(dialogue.eventType));
    }

    @Test
    public void moduleLookupIsCaseAndSpaceInsensitive() {
        assertEquals(AiPracticeType.WRITING, AiPracticeType.fromModule(" Writing "));
        assertEquals(AiPracticeType.SPEAKING, AiPracticeType.fromModule("SPEAKING"));
    }

    @Test
    public void unknownModuleIsIgnoredRatherThanGuessed() {
        assertNull(AiPracticeType.fromModule("ocr-whatever"));
        assertNull(AiPracticeType.fromModule(""));
        assertNull(AiPracticeType.fromModule(null));
    }

    @Test
    public void contextAnalysisFeedsNoDailyTask() {
        AiPracticeType context = AiPracticeType.fromModule("context");
        assertFalse("looking a word up is not a study session to tick off",
                context.advancesTask());
        assertTrue(AiPracticeType.DIALOGUE.advancesTask());
        assertEquals(StudyTaskType.AI_DRILL, AiPracticeType.DIALOGUE.taskType);
        assertEquals(StudyTaskType.WRITING, AiPracticeType.WRITING.taskType);
        assertEquals(StudyTaskType.TRANSLATION, AiPracticeType.TRANSLATION.taskType);
    }
}
