package com.myapp.myapplication.ui.ai;

/** Minimal recovery policy shared by conversation rendering and local draft recovery. */
final class SpeakingTurnRecovery {
    enum Next { HISTORY, FEEDBACK_FIRST, RETRY_DRAFT }

    static Next resolve(String conversation, String heldId, String latestAiTurnId,
                        boolean latestAiIsScored, boolean draftAlreadyInHistory, Draft draft) {
        if (present(heldId) && heldId.equals(latestAiTurnId) && latestAiIsScored) {
            return Next.FEEDBACK_FIRST;
        }
        if (draft != null && draft.validFor(conversation) && !draftAlreadyInHistory) {
            return Next.RETRY_DRAFT;
        }
        return Next.HISTORY;
    }

    static boolean present(String value) {
        return value != null && !value.trim().isEmpty();
    }

    static final class Draft {
        final String conversationId;
        final String requestId;
        final String text;
        final boolean voice;
        final boolean skip;

        Draft(String conversationId, String requestId, String text, boolean voice, boolean skip) {
            this.conversationId = conversationId;
            this.requestId = requestId;
            this.text = text;
            this.voice = voice;
            this.skip = skip;
        }

        boolean validFor(String conversation) {
            return present(conversation) && conversation.equals(conversationId)
                    && present(requestId) && requestId.length() >= 6 && requestId.length() <= 64
                    && present(text) && text.codePointCount(0, text.length()) <= 2000;
        }
    }

    private SpeakingTurnRecovery() {}
}
