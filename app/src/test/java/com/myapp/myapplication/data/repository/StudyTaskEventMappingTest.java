package com.myapp.myapplication.data.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import com.myapp.myapplication.core.plan.StudyTaskType;
import com.myapp.myapplication.data.local.entity.StudyEventEntity;

import org.junit.Test;

import java.util.EnumMap;
import java.util.Map;

/**
 * Task → event mapping is load-bearing: the diagnosis counts events by type, so a mis-mapped task
 * would make a speaking session look like a vocabulary review. This test is the guard against a
 * repeat of that defect.
 */
public class StudyTaskEventMappingTest {

    @Test
    public void everyTaskTypeHasAnExplicitEvent() {
        Map<StudyTaskType, String> expected = new EnumMap<>(StudyTaskType.class);
        expected.put(StudyTaskType.NEW_WORDS, StudyEventEntity.TYPE_WORD_FIRST_LEARN);
        expected.put(StudyTaskType.DUE_REVIEW, StudyEventEntity.TYPE_WORD_REVIEW);
        expected.put(StudyTaskType.WEAK_WORDS, StudyEventEntity.TYPE_WORD_REVIEW);
        expected.put(StudyTaskType.WRONG_QUESTIONS, StudyEventEntity.TYPE_WRONG_RETRY);
        expected.put(StudyTaskType.SPEAKING, StudyEventEntity.TYPE_SPEAKING);
        expected.put(StudyTaskType.LISTENING, StudyEventEntity.TYPE_LISTENING);
        expected.put(StudyTaskType.WRITING, StudyEventEntity.TYPE_WRITING_REVIEW);
        expected.put(StudyTaskType.TRANSLATION, StudyEventEntity.TYPE_TRANSLATION_REVIEW);
        expected.put(StudyTaskType.READING, StudyEventEntity.TYPE_EXAM_ATTEMPT);
        expected.put(StudyTaskType.MOCK_EXAM, StudyEventEntity.TYPE_EXAM_ATTEMPT);
        expected.put(StudyTaskType.AI_DRILL, StudyEventEntity.TYPE_PRACTICE);

        for (StudyTaskType type : StudyTaskType.values()) {
            assertEquals(type.name(), expected.get(type), StudyPlanRepository.eventTypeFor(type));
        }
    }

    @Test
    public void nonVocabularyTasksAreNotRecordedAsVocabularyReviews() {
        for (StudyTaskType type : StudyTaskType.values()) {
            if (type.module == StudyTaskType.Module.VOCABULARY) {
                continue;
            }
            assertNotEquals(type.name() + " must not masquerade as a word review",
                    StudyEventEntity.TYPE_WORD_REVIEW, StudyPlanRepository.eventTypeFor(type));
            assertNotEquals(type.name() + " must not masquerade as a first learn",
                    StudyEventEntity.TYPE_WORD_FIRST_LEARN, StudyPlanRepository.eventTypeFor(type));
        }
    }

    @Test
    public void nullTaskTypeFallsBackToGenericPractice() {
        assertEquals(StudyEventEntity.TYPE_PRACTICE, StudyPlanRepository.eventTypeFor(null));
    }
}
