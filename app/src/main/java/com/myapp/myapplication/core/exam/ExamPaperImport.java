package com.myapp.myapplication.core.exam;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.myapp.myapplication.data.remote.dto.ExamDtos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Imports practice papers from a documented JSON document.
 *
 * <p>The format is intentionally boring and strictly validated, because a paper with a wrong
 * answer key teaches the learner the wrong thing. The rules:</p>
 *
 * <pre>
 * {
 *   "schema_version": 1,
 *   "source_type": "USER_IMPORTED",          // USER_IMPORTED | OPEN_LICENSED | ORIGINAL_MOCK
 *   "source": "某出版社/自建",
 *   "source_url": "https://example.com/x",   // optional
 *   "license": "CC BY-NC 4.0",               // required for OPEN_LICENSED
 *   "data_version": "2026-12-01",
 *   "papers": [{
 *     "id": "user-cet4-2024-12-v1",
 *     "system_id": "CET4", "year": 2024, "month": 12, "paper_no": 1,
 *     "title": "…（自建练习）", "duration_min": 30, "total_score": 100,
 *     "sections": [{
 *       "id": "s1", "section_type": "READING", "title": "…", "section_order": 1,
 *       "time_limit_min": 10, "passage_text": "…",
 *       "questions": [{
 *         "id": "q1", "question_no": 1, "question_type": "SINGLE_CHOICE",
 *         "stem": "…", "score": 2,
 *         "options": ["…", "…", "…", "…"],   // "A. " prefix added when missing
 *         "correct_answer": "B", "official_analysis": "…"
 *       }]
 *     }]
 *   }]
 * }
 * </pre>
 *
 * <p>An import file may <b>never</b> claim to be an official past paper. That is not modesty:
 * {@code ExamSourceType.VERIFIED_OFFICIAL} is the only value that unlocks
 * {@code OFFICIAL_VERIFIED} answers elsewhere in the app, so allowing a file to declare it would
 * let any text file masquerade as a verified answer key. Imported answers are always
 * {@code PRACTICE_KEY}.</p>
 */
public final class ExamPaperImport {

    public static final int SCHEMA_VERSION = 1;
    private static final String PRACTICE_KEY = "PRACTICE_KEY";
    private static final String SINGLE = "SINGLE_CHOICE";
    private static final List<String> LETTERS = Arrays.asList("A", "B", "C", "D");

    /** Outcome of parsing one document. Never throws: every problem lands in {@link #errors}. */
    public static class Report {
        public final List<ExamDtos.PaperPayload> papers = new ArrayList<>();
        public final List<String> errors = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
        public String sourceType;
        public String source;
        public String sourceUrl;
        public String license;
        public String dataVersion;
        public int questionCount;

        public boolean hasErrors() {
            return !errors.isEmpty();
        }

        /** True when nothing at all could be imported. */
        public boolean isEmpty() {
            return papers.isEmpty();
        }

        public String summary() {
            if (isEmpty()) {
                return "没有可导入的试卷";
            }
            return "共 " + papers.size() + " 套试卷、" + questionCount + " 道题目"
                    + (errors.isEmpty() ? "" : "，" + errors.size() + " 处问题被跳过");
        }
    }

    private ExamPaperImport() {
    }

    public static Report parse(String json) {
        return parse(json, new Gson());
    }

    public static Report parse(String json, Gson gson) {
        Report report = new Report();
        if (json == null || json.trim().isEmpty()) {
            report.errors.add("文件为空");
            return report;
        }
        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                report.errors.add("文件根节点必须是一个 JSON 对象");
                return report;
            }
            root = parsed.getAsJsonObject();
        } catch (RuntimeException error) {
            report.errors.add("JSON 解析失败：" + error.getMessage());
            return report;
        }

        int version = intOr(root, "schema_version", -1);
        if (version != SCHEMA_VERSION) {
            report.errors.add("schema_version 必须是 " + SCHEMA_VERSION + "，实际为 "
                    + (version < 0 ? "缺失" : String.valueOf(version)));
            return report;
        }

        String declared = stringOr(root, "source_type", "");
        ExamSourceType type = ExamSourceType.fromStored(declared);
        // Unknown values degrade to STRUCTURAL_DEMO, and official/AI claims are not importable,
        // so a single allow-list check closes every path to a falsely verified paper.
        if (!isImportable(type)) {
            report.errors.add("source_type 只允许 USER_IMPORTED、OPEN_LICENSED 或 ORIGINAL_MOCK，实际为 "
                    + (declared.isEmpty() ? "缺失" : declared));
            return report;
        }
        report.sourceType = type.name();
        report.source = stringOr(root, "source", "");
        report.sourceUrl = stringOr(root, "source_url", "");
        report.license = stringOr(root, "license", "");
        report.dataVersion = stringOr(root, "data_version", "");
        if (type == ExamSourceType.OPEN_LICENSED && report.license.isEmpty()) {
            report.errors.add("source_type 为 OPEN_LICENSED 时必须提供 license");
            return report;
        }
        if (report.license.isEmpty()) {
            report.warnings.add("未提供 license，本次导入的词条/试卷将标记为来源待确认");
        }

        JsonElement papersNode = root.get("papers");
        if (papersNode == null || !papersNode.isJsonArray() || papersNode.getAsJsonArray().size() == 0) {
            report.errors.add("papers 必须是非空数组");
            return report;
        }

        Set<String> seenPaperIds = new HashSet<>();
        for (JsonElement element : papersNode.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                report.errors.add("papers 中存在非对象元素，已跳过");
                continue;
            }
            parsePaper(element.getAsJsonObject(), report, seenPaperIds);
        }
        return report;
    }

    private static boolean isImportable(ExamSourceType type) {
        return type == ExamSourceType.USER_IMPORTED
                || type == ExamSourceType.OPEN_LICENSED
                || type == ExamSourceType.ORIGINAL_MOCK;
    }

    private static void parsePaper(JsonObject paperNode, Report report, Set<String> seenPaperIds) {
        String paperId = stringOr(paperNode, "id", "").trim();
        String title = stringOr(paperNode, "title", "").trim();
        String systemId = stringOr(paperNode, "system_id", "").trim();
        if (paperId.isEmpty()) {
            report.errors.add("试卷缺少 id，已跳过");
            return;
        }
        if (!seenPaperIds.add(paperId)) {
            report.errors.add("试卷 id「" + paperId + "」在文件内重复，已跳过");
            return;
        }
        if (title.isEmpty()) {
            report.errors.add("试卷「" + paperId + "」缺少标题，已跳过");
            return;
        }
        if (systemId.isEmpty()) {
            report.errors.add("试卷「" + paperId + "」缺少 system_id，已跳过");
            return;
        }
        JsonElement sectionsNode = paperNode.get("sections");
        if (sectionsNode == null || !sectionsNode.isJsonArray()
                || sectionsNode.getAsJsonArray().size() == 0) {
            report.errors.add("试卷「" + paperId + "」没有 sections，已跳过");
            return;
        }

        ExamDtos.PaperPayload paper = new ExamDtos.PaperPayload();
        paper.id = paperId;
        paper.systemId = systemId;
        paper.year = intOr(paperNode, "year", 0);
        paper.month = intOr(paperNode, "month", 0);
        paper.paperNo = intOr(paperNode, "paper_no", 0);
        paper.title = title;
        paper.sourceType = report.sourceType;
        paper.durationMin = intOr(paperNode, "duration_min", 0);
        paper.totalScore = doubleOr(paperNode, "total_score", 0);
        paper.sections = new ArrayList<>();

        int sectionOrder = 0;
        for (JsonElement sectionElement : sectionsNode.getAsJsonArray()) {
            if (!sectionElement.isJsonObject()) {
                report.errors.add("试卷「" + paperId + "」存在非对象 section，已跳过该 section");
                continue;
            }
            JsonObject sectionNode = sectionElement.getAsJsonObject();
            ExamDtos.SectionPayload section = new ExamDtos.SectionPayload();
            sectionOrder++;
            section.id = orDefault(stringOr(sectionNode, "id", ""), paperId + "-s" + sectionOrder);
            section.sectionType = orDefault(stringOr(sectionNode, "section_type", ""), "READING");
            section.title = stringOr(sectionNode, "title", "");
            section.sectionOrder = intOr(sectionNode, "section_order", sectionOrder);
            section.timeLimitMin = intOr(sectionNode, "time_limit_min", 0);
            section.passageText = stringOr(sectionNode, "passage_text", "");
            section.questions = new ArrayList<>();

            JsonElement questionsNode = sectionNode.get("questions");
            if (questionsNode == null || !questionsNode.isJsonArray()
                    || questionsNode.getAsJsonArray().size() == 0) {
                report.errors.add("试卷「" + paperId + "」的 section「" + section.id + "」没有题目，已跳过");
                continue;
            }
            int questionNo = 0;
            for (JsonElement questionElement : questionsNode.getAsJsonArray()) {
                if (!questionElement.isJsonObject()) {
                    report.errors.add("试卷「" + paperId + "」存在非对象题目，已跳过");
                    continue;
                }
                questionNo++;
                ExamDtos.QuestionPayload question =
                        parseQuestion(questionElement.getAsJsonObject(), paperId, section.id, questionNo, report);
                if (question != null) {
                    section.questions.add(question);
                }
            }
            if (!section.questions.isEmpty()) {
                paper.sections.add(section);
                report.questionCount += section.questions.size();
            }
        }

        if (paper.sections.isEmpty()) {
            report.errors.add("试卷「" + paperId + "」没有有效题目，已跳过");
            return;
        }
        if (paper.durationMin <= 0) {
            paper.durationMin = 60;
            report.warnings.add("试卷「" + paperId + "」未提供时长，按 60 分钟处理");
        }
        report.papers.add(paper);
    }

    private static ExamDtos.QuestionPayload parseQuestion(JsonObject node, String paperId,
                                                          String sectionId, int fallbackNo,
                                                          Report report) {
        String where = "试卷「" + paperId + "」/" + sectionId + " 第 " + fallbackNo + " 题";
        String id = stringOr(node, "id", "").trim();
        String stem = stringOr(node, "stem", "").trim();
        if (id.isEmpty()) {
            report.errors.add(where + "缺少 id，已跳过");
            return null;
        }
        if (stem.isEmpty()) {
            report.errors.add(where + "（" + id + "）缺少题干，已跳过");
            return null;
        }
        String type = orDefault(stringOr(node, "question_type", ""), SINGLE);
        if (!SINGLE.equalsIgnoreCase(type)) {
            report.errors.add(where + "（" + id + "）题型 " + type
                    + " 暂不支持导入，仅支持 " + SINGLE + "，已跳过");
            return null;
        }

        JsonElement optionsNode = node.get("options");
        if (optionsNode == null || !optionsNode.isJsonArray()
                || optionsNode.getAsJsonArray().size() != 4) {
            report.errors.add(where + "（" + id + "）必须提供 4 个选项，已跳过");
            return null;
        }
        List<String> options = new ArrayList<>(4);
        int index = 0;
        for (JsonElement optionElement : optionsNode.getAsJsonArray()) {
            String text = optionElement == null || optionElement.isJsonNull()
                    ? "" : optionElement.getAsString().trim();
            if (text.isEmpty()) {
                report.errors.add(where + "（" + id + "）存在空选项，已跳过");
                return null;
            }
            // Accept both "A. text" and bare "text"; storage always carries the letter prefix so
            // the answer letter can be matched by the exam engine without extra parsing.
            String prefixed = text.matches("^[A-Da-d][.、)]\\s*.*") ? text : LETTERS.get(index) + ". " + text;
            options.add(prefixed);
            index++;
        }

        String answer = stringOr(node, "correct_answer", "").trim().toUpperCase(Locale.ROOT);
        if (answer.length() > 1) {
            answer = answer.substring(0, 1);
        }
        if (!LETTERS.contains(answer)) {
            report.errors.add(where + "（" + id + "）答案必须是 A/B/C/D，已跳过");
            return null;
        }

        ExamDtos.QuestionPayload question = new ExamDtos.QuestionPayload();
        question.id = id;
        question.questionNo = intOr(node, "question_no", fallbackNo);
        question.questionType = SINGLE;
        question.stem = stem;
        question.score = doubleOr(node, "score", 0);
        question.options = options;
        question.correctAnswer = answer;
        // Imports never carry an answer key we have verified ourselves.
        question.answerStatus = PRACTICE_KEY;
        question.officialAnalysis = stringOr(node, "official_analysis", "");
        return question;
    }

    /**
     * Injects provenance into an already-serialised paper payload.
     *
     * <p>The payload DTO mirrors the server contract and must not grow client-only fields, so
     * provenance is added as a sibling object. Readers deserialising into
     * {@code PaperPayload} simply ignore it; the export/audit path can read it back.</p>
     */
    public static String withProvenance(String payloadJson, Report report, long importedAt) {
        JsonObject payload = JsonParser.parseString(payloadJson).getAsJsonObject();
        JsonObject provenance = new JsonObject();
        provenance.addProperty("source_type", report.sourceType);
        provenance.addProperty("source", report.source == null ? "" : report.source);
        provenance.addProperty("source_url", report.sourceUrl == null ? "" : report.sourceUrl);
        provenance.addProperty("license", report.license == null ? "" : report.license);
        provenance.addProperty("data_version", report.dataVersion == null ? "" : report.dataVersion);
        provenance.addProperty("imported_at", importedAt);
        provenance.addProperty("verification_status",
                report.license != null && !report.license.isEmpty() ? "LICENSE_DECLARED" : "USER_PROVIDED");
        payload.add("provenance", provenance);
        return payload.toString();
    }

    /** All paper ids in the document, for the "already imported" pre-check. */
    public static List<String> paperIds(Report report) {
        List<String> ids = new ArrayList<>();
        for (ExamDtos.PaperPayload paper : report.papers) {
            ids.add(paper.id);
        }
        return ids;
    }

    private static String stringOr(JsonObject node, String key, String fallback) {
        JsonElement element = node.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        return element.getAsString();
    }

    private static int intOr(JsonObject node, String key, int fallback) {
        JsonElement element = node.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return element.getAsInt();
        } catch (RuntimeException error) {
            return fallback;
        }
    }

    private static double doubleOr(JsonObject node, String key, double fallback) {
        JsonElement element = node.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return element.getAsDouble();
        } catch (RuntimeException error) {
            return fallback;
        }
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }
}
