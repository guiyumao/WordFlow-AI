package com.myapp.myapplication.data.remote.dto;

import com.google.gson.annotations.SerializedName;

import java.util.List;

public final class ExamDtos {

    private ExamDtos() {
    }

    public static class PaperPayload {
        public String id;
        @SerializedName("system_id")
        public String systemId;
        public int year;
        public int month;
        @SerializedName("paper_no")
        public int paperNo;
        public String title;
        @SerializedName("source_type")
        public String sourceType;
        @SerializedName("duration_min")
        public int durationMin;
        @SerializedName("total_score")
        public double totalScore;
        public List<SectionPayload> sections;
    }

    public static class SectionPayload {
        public String id;
        @SerializedName("section_type")
        public String sectionType;
        public String title;
        @SerializedName("section_order")
        public int sectionOrder;
        @SerializedName("time_limit_min")
        public int timeLimitMin;
        @SerializedName("passage_text")
        public String passageText;
        public List<QuestionPayload> questions;
    }

    public static class QuestionPayload {
        public String id;
        @SerializedName("question_no")
        public int questionNo;
        @SerializedName("question_type")
        public String questionType;
        public String stem;
        public double score;
        public List<String> options;
        @SerializedName("correct_answer")
        public String correctAnswer;
        @SerializedName("answer_status")
        public String answerStatus;
        @SerializedName("official_analysis")
        public String officialAnalysis;
    }

    public static class ImportResponse {
        @SerializedName("paper_id")
        public String paperId;
        @SerializedName("parsed_questions_count")
        public int parsedQuestionsCount;
        public PaperPayload paper;
    }

    public static class ExplainRequest {
        @SerializedName("question_id")
        public String questionId;
        @SerializedName("question_stem")
        public String questionStem;
        public List<String> options;
        public String passage;
        @SerializedName("official_answer")
        public String officialAnswer;
        @SerializedName("answer_status")
        public String answerStatus;
        @SerializedName("follow_up")
        public String followUp;

        public ExplainRequest(String questionId, String questionStem, List<String> options,
                              String passage, String officialAnswer, String answerStatus, String followUp) {
            this.questionId = questionId;
            this.questionStem = questionStem;
            this.options = options;
            this.passage = passage;
            this.officialAnswer = officialAnswer;
            this.answerStatus = answerStatus;
            this.followUp = followUp;
        }
    }

    public static class ExplainResponse {
        @SerializedName("is_preview")
        public Boolean isPreview;
        @SerializedName("disclaimer_zh")
        public String disclaimerZh;
        @SerializedName("correct_answer")
        public String correctAnswer;
        @SerializedName("option_analyses")
        public List<String> optionAnalyses;
        @SerializedName("passage_location")
        public String passageLocation;
        @SerializedName("key_vocab")
        public List<String> keyVocab;
        @SerializedName("grammar_points")
        public List<String> grammarPoints;
        @SerializedName("solving_tips_zh")
        public String solvingTipsZh;
    }
}
