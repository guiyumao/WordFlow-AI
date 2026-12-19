package com.myapp.myapplication.data.remote.dto;

import com.google.gson.annotations.SerializedName;

import java.util.List;

public final class AiDtos {

    private AiDtos() {
    }

    public static class StoryRequest {
        @SerializedName("target_words")
        public List<String> targetWords;
        @SerializedName("exam_system")
        public String examSystem;
        @SerializedName("cefr_level")
        public String cefrLevel;
        public String theme;

        public StoryRequest(List<String> targetWords, String examSystem, String cefrLevel, String theme) {
            this.targetWords = targetWords;
            this.examSystem = examSystem;
            this.cefrLevel = cefrLevel;
            this.theme = theme;
        }
    }

    public static class StorySentence {
        public String en;
        public String zh;
        @SerializedName("grammar_note")
        public String grammarNote;
    }

    public static class QuizItem {
        public String question;
        public List<String> options;
        @SerializedName("answer_index")
        public int answerIndex;
        @SerializedName("explanation_zh")
        public String explanationZh;
    }

    public static class StoryResponse {
        @SerializedName("is_preview")
        public boolean isPreview;
        @SerializedName("story_id")
        public String storyId;
        public String title;
        @SerializedName("content_en")
        public String contentEn;
        public List<StorySentence> sentences;
        public List<QuizItem> quiz;
    }

    public static class ContextRequest {
        @SerializedName("context_text")
        public String contextText;
        @SerializedName("target_words")
        public List<String> targetWords;

        public ContextRequest(String contextText, List<String> targetWords) {
            this.contextText = contextText;
            this.targetWords = targetWords;
        }
    }

    public static class ContextAnalysisItem {
        public String word;
        public String pos;
        @SerializedName("context_meaning_zh")
        public String contextMeaningZh;
        @SerializedName("grammar_role")
        public String grammarRole;
        @SerializedName("common_mistake_zh")
        public String commonMistakeZh;
    }

    public static class ContextResponse {
        public List<ContextAnalysisItem> analyses;
        @SerializedName("is_preview")
        public Boolean isPreview;
    }

    public static class DialogueStartRequest {
        public String scenario;
        @SerializedName("role_name")
        public String roleName;
        @SerializedName("cefr_level")
        public String cefrLevel;
        @SerializedName("target_words")
        public List<String> targetWords;

        public DialogueStartRequest(String scenario, String roleName, String cefrLevel, List<String> targetWords) {
            this.scenario = scenario;
            this.roleName = roleName;
            this.cefrLevel = cefrLevel;
            this.targetWords = targetWords;
        }
    }

    public static class DialogueStartResponse {
        @SerializedName("conversation_id")
        public String conversationId;
        @SerializedName("opening_message")
        public String openingMessage;
        @SerializedName("opening_zh")
        public String openingZh;
        @SerializedName("is_preview")
        public boolean isPreview;
    }

    public static class ConversationSummary {
        @SerializedName("conversation_id")
        public String conversationId;
        public String scenario;
        public String role;
        @SerializedName("cefr_level")
        public String cefrLevel;
        @SerializedName("turn_count")
        public int turnCount;
        @SerializedName("preview_text")
        public String previewText;
        @SerializedName("created_at")
        public String createdAt;
    }

    public static class ConversationListResponse {
        public List<ConversationSummary> items;
    }

    public static class SpeakingCoachScore {
        public int total;
        public int relevance;
        public int grammar;
        public int vocabulary;
        public int clarity;
    }

    public static class SpeakingCoachTurnRequest {
        @SerializedName("request_id")
        public String requestId;
        public String content;
        @SerializedName("is_voice")
        public boolean isVoice;
        @SerializedName("skip_feedback")
        public boolean skipFeedback;

        public SpeakingCoachTurnRequest(String requestId, String content, boolean isVoice, boolean skipFeedback) {
            this.requestId = requestId;
            this.content = content;
            this.isVoice = isVoice;
            this.skipFeedback = skipFeedback;
        }
    }

    public static class SpeakingCoachTurnResponse {
        @SerializedName("request_id")
        public String requestId;
        @SerializedName("conversation_id")
        public String conversationId;
        public SpeakingCoachScore score;
        @SerializedName("highlighted_fragment")
        public String highlightedFragment;
        @SerializedName("issues_zh")
        public List<String> issuesZh;
        @SerializedName("natural_rewrite")
        public String naturalRewrite;
        @SerializedName("summary_zh")
        public String summaryZh;
        public String reply;
        @SerializedName("reply_zh")
        public String replyZh;
        @SerializedName("used_target_words")
        public List<String> usedTargetWords;
        @SerializedName("pronunciation_note")
        public String pronunciationNote;
        @SerializedName("feedback_skipped")
        public boolean feedbackSkipped;
        @SerializedName("is_preview")
        public boolean isPreview;
        public boolean deduplicated;
    }

    public static class DialogueMessageRequest {
        public String content;
        @SerializedName("is_voice")
        public boolean isVoice;

        public DialogueMessageRequest(String content, boolean isVoice) {
            this.content = content;
            this.isVoice = isVoice;
        }
    }

    public static class DialogueMessageResponse {
        public String reply;
        @SerializedName("is_preview")
        public boolean isPreview;
        @SerializedName("has_error")
        public boolean hasError;
        public String correction;
        @SerializedName("better_expression")
        public String betterExpression;
        @SerializedName("used_target_words")
        public List<String> usedTargetWords;
    }

    public static class DialogueHistory {
        @SerializedName("conversation_id")
        public String conversationId;
        public String scenario;
        public String role;
        @SerializedName("cefr_level")
        public String cefrLevel;
        @SerializedName("target_words")
        public List<String> targetWords;
        @SerializedName("used_target_words")
        public List<String> usedTargetWords;
        public List<DialogueHistoryMessage> messages;
    }

    public static class DialogueHistoryMessage extends DialogueMessageResponse {
        public String sender;
        public String content;
        public String kind;
        @SerializedName("request_id")
        public String requestId;
        public SpeakingCoachScore score;
        @SerializedName("highlighted_fragment")
        public String highlightedFragment;
        @SerializedName("issues_zh")
        public List<String> issuesZh;
        @SerializedName("natural_rewrite")
        public String naturalRewrite;
        @SerializedName("summary_zh")
        public String summaryZh;
        @SerializedName("reply_zh")
        public String replyZh;
        @SerializedName("pronunciation_note")
        public String pronunciationNote;
        @SerializedName("feedback_skipped")
        public boolean feedbackSkipped;
        @SerializedName("is_opening")
        public boolean isOpening;
    }

    public static class SpeakingAnalyzeRequest {
        public String mode;
        @SerializedName("reference_text")
        public String referenceText;
        public String transcript;

        public SpeakingAnalyzeRequest(String mode, String referenceText, String transcript) {
            this.mode = mode;
            this.referenceText = referenceText;
            this.transcript = transcript;
        }
    }

    public static class SpeakingAnalyzeResponse {
        @SerializedName("grammar_issues")
        public List<String> grammarIssues;
        @SerializedName("vocab_issues")
        public List<String> vocabIssues;
        public String naturalness;
        @SerializedName("optimized_text")
        public String optimizedText;
        @SerializedName("pronunciation_note")
        public String pronunciationNote;
        @SerializedName("is_preview")
        public boolean isPreview;
    }

    public static class WritingCorrectRequest {
        @SerializedName("prompt_title")
        public String promptTitle;
        public String text;
        @SerializedName("exam_type")
        public String examType;

        public WritingCorrectRequest(String promptTitle, String text, String examType) {
            this.promptTitle = promptTitle;
            this.text = text;
            this.examType = examType;
        }
    }

    public static class WritingErrorItem {
        public String original;
        public String correction;
        @SerializedName("reason_zh")
        public String reasonZh;
    }

    public static class WritingStyleItem {
        public String original;
        public String suggestion;
        @SerializedName("reason_zh")
        public String reasonZh;
    }

    public static class WritingCorrectResponse {
        @SerializedName("is_preview")
        public boolean isPreview;
        @SerializedName("corrected_text")
        public String correctedText;
        @SerializedName("objective_errors")
        public List<WritingErrorItem> objectiveErrors;
        @SerializedName("style_suggestions")
        public List<WritingStyleItem> styleSuggestions;
        @SerializedName("summary_zh")
        public String summaryZh;
        @SerializedName("est_score_note")
        public String estScoreNote;
    }

    public static class ReadingGenerateRequest {
        @SerializedName("cefr_level")
        public String cefrLevel;
        @SerializedName("exam_type")
        public String examType;
        @SerializedName("include_words")
        public List<String> includeWords;

        public ReadingGenerateRequest(String cefrLevel, String examType, List<String> includeWords) {
            this.cefrLevel = cefrLevel;
            this.examType = examType;
            this.includeWords = includeWords;
        }
    }

    public static class ReadingSentence {
        public String en;
        public String zh;
        @SerializedName("is_long_sentence")
        public boolean isLongSentence;
        @SerializedName("syntax_analysis_zh")
        public String syntaxAnalysisZh;
    }

    public static class ReadingGenerateResponse {
        public String title;
        @SerializedName("content_en")
        public String contentEn;
        public List<ReadingSentence> sentences;
        public List<QuizItem> quiz;
        @SerializedName("is_preview")
        public boolean isPreview;
    }

    public static class OcrAnalyzeRequest {
        @SerializedName("context_text")
        public String contextText;
        @SerializedName("unknown_words")
        public List<String> unknownWords;

        public OcrAnalyzeRequest(String contextText, List<String> unknownWords) {
            this.contextText = contextText;
            this.unknownWords = unknownWords;
        }
    }
}
