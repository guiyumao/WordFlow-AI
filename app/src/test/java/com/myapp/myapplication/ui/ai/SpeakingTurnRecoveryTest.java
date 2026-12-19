package com.myapp.myapplication.ui.ai;

import org.junit.Test;

import static org.junit.Assert.*;

public class SpeakingTurnRecoveryTest {
    private final SpeakingTurnRecovery.Draft draft =
            new SpeakingTurnRecovery.Draft("conv-a", "request-a", "I want one coffee big.", true, false);

    @Test public void scoredTurnRemainsAtFeedbackUntilReceiptIsCleared() {
        assertEquals(SpeakingTurnRecovery.Next.FEEDBACK_FIRST,
                SpeakingTurnRecovery.resolve("conv-a", "request-a", "request-a", true, true, draft));
        assertEquals(SpeakingTurnRecovery.Next.HISTORY,
                SpeakingTurnRecovery.resolve("conv-a", "", "request-a", true, true, null));
    }

    @Test public void failedOrInterruptedTurnKeepsTextAndRequestId() {
        assertEquals(SpeakingTurnRecovery.Next.RETRY_DRAFT,
                SpeakingTurnRecovery.resolve("conv-a", "request-a", null, false, false, draft));
        assertEquals("request-a", draft.requestId);
        assertEquals("I want one coffee big.", draft.text);
        assertTrue(draft.voice);
        assertFalse(draft.skip);
    }

    @Test public void committedSkipNeverInventsFeedbackOrResends() {
        var skipped = new SpeakingTurnRecovery.Draft("conv-a", "request-a", "Iced, please.", false, true);
        assertEquals(SpeakingTurnRecovery.Next.HISTORY,
                SpeakingTurnRecovery.resolve("conv-a", "request-a", "request-a", false, true, skipped));
    }

    @Test public void draftCannotCrossConversationOrOverrideCommittedHistory() {
        assertEquals(SpeakingTurnRecovery.Next.HISTORY,
                SpeakingTurnRecovery.resolve("conv-b", "", null, false, false, draft));
        assertEquals(SpeakingTurnRecovery.Next.HISTORY,
                SpeakingTurnRecovery.resolve("conv-a", "request-a", "newer", true, true, draft));
    }

    @Test public void truncatedOrBlankDraftDoesNotGetRetried() {
        assertFalse(new SpeakingTurnRecovery.Draft("conv-a", "abc", "text", false, false).validFor("conv-a"));
        assertFalse(new SpeakingTurnRecovery.Draft("conv-a", "request-a", "  ", false, false).validFor("conv-a"));
        assertFalse(new SpeakingTurnRecovery.Draft("conv-a", "request-a", "x".repeat(2001), false, false).validFor("conv-a"));
        assertTrue(new SpeakingTurnRecovery.Draft("conv-a", "request-a", "😀".repeat(2000), false, false).validFor("conv-a"));
    }
}
