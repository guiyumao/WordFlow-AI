package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.myapp.myapplication.core.exam.ExamPaperImport;

import org.junit.Test;

import java.util.Arrays;

/**
 * The importer is a trust boundary: a text file must not be able to hand the app an answer key it
 * presents as official. These tests pin the validation rules, including the rejections.
 */
public class ExamPaperImportTest {

    private static String document(String sourceType, String license, String papersJson) {
        return "{\"schema_version\":1,\"source_type\":\"" + sourceType + "\","
                + "\"source\":\"自建\",\"license\":\"" + license + "\","
                + "\"data_version\":\"2026-12-01\",\"papers\":" + papersJson + "}";
    }

    private static String question(String id, String stem, String options, String answer) {
        return "{\"id\":\"" + id + "\",\"question_no\":1,\"question_type\":\"SINGLE_CHOICE\","
                + "\"stem\":\"" + stem + "\",\"score\":2,\"options\":" + options + ","
                + "\"correct_answer\":\"" + answer + "\",\"official_analysis\":\"因为如此\"}";
    }

    private static String paper(String id, String questionsJson) {
        return "[{\"id\":\"" + id + "\",\"system_id\":\"CET4\",\"year\":2024,\"month\":12,"
                + "\"paper_no\":1,\"title\":\"自建练习\",\"duration_min\":30,\"total_score\":100,"
                + "\"sections\":[{\"id\":\"s1\",\"section_type\":\"READING\",\"section_order\":1,"
                + "\"time_limit_min\":10,\"passage_text\":\"Some passage.\","
                + "\"questions\":" + questionsJson + "}]}]";
    }

    private static final String FOUR_OPTIONS =
            "[\"first\",\"second\",\"third\",\"fourth\"]";

    @Test
    public void validDocumentImportsAndForcesPracticeKey() {
        String json = document("USER_IMPORTED", "USER_PROVIDED", paper("user-1",
                "[" + question("q1", "What is it?", FOUR_OPTIONS, "B") + "," +
                        question("q2", "Why?", FOUR_OPTIONS, "C") + "]"));

        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertTrue(report.errors.toString(), report.errors.isEmpty());
        assertEquals(1, report.papers.size());
        assertEquals(2, report.questionCount);
        assertEquals("USER_IMPORTED", report.papers.get(0).sourceType);
        assertEquals("PRACTICE_KEY", report.papers.get(0).sections.get(0).questions.get(0).answerStatus);
        assertEquals("B", report.papers.get(0).sections.get(0).questions.get(0).correctAnswer);
    }

    @Test
    public void optionLettersAreAddedWhenMissing() {
        String json = document("USER_IMPORTED", "USER_PROVIDED", paper("user-2",
                "[" + question("q1", "Stem", FOUR_OPTIONS, "A") + "]"));
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertEquals(Arrays.asList("A. first", "B. second", "C. third", "D. fourth"),
                report.papers.get(0).sections.get(0).questions.get(0).options);
    }

    @Test
    public void existingOptionLettersAreKept() {
        String json = document("USER_IMPORTED", "USER_PROVIDED", paper("user-3",
                "[" + question("q1", "Stem", "[\"A) aa\",\"B) bb\",\"C) cc\",\"D) dd\"]", "D") + "]"));
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertEquals("A) aa", report.papers.get(0).sections.get(0).questions.get(0).options.get(0));
    }

    @Test
    public void officialClaimIsRejected() {
        String json = document("OFFICIAL_PAST_PAPER", "", paper("fake-official",
                "[" + question("q1", "Stem", FOUR_OPTIONS, "A") + "]"));
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertTrue(report.isEmpty());
        assertTrue(report.hasErrors());
        assertTrue(report.errors.get(0).contains("source_type"));
    }

    @Test
    public void verifiedOfficialLiteralIsAlsoRejected() {
        String json = document("VERIFIED_OFFICIAL", "CC BY 4.0", paper("fake-2",
                "[" + question("q1", "Stem", FOUR_OPTIONS, "A") + "]"));
        assertTrue(ExamPaperImport.parse(json).isEmpty());
    }

    @Test
    public void unknownSourceTypeIsRejected() {
        String json = document("SOMETHING_CLEVER", "", paper("p",
                "[" + question("q1", "Stem", FOUR_OPTIONS, "A") + "]"));
        assertTrue(ExamPaperImport.parse(json).isEmpty());
    }

    @Test
    public void openLicensedRequiresLicense() {
        String json = document("OPEN_LICENSED", "", paper("p",
                "[" + question("q1", "Stem", FOUR_OPTIONS, "A") + "]"));
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertTrue(report.isEmpty());
        assertTrue(report.errors.get(0).contains("license"));
    }

    @Test
    public void openLicensedWithLicenseIsAccepted() {
        String json = document("OPEN_LICENSED", "CC BY-NC 4.0", paper("p",
                "[" + question("q1", "Stem", FOUR_OPTIONS, "A") + "]"));
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertTrue(report.errors.toString(), report.errors.isEmpty());
        assertEquals("OPEN_LICENSED", report.sourceType);
    }

    @Test
    public void missingLicenseOnlyWarns() {
        String json = document("USER_IMPORTED", "", paper("p",
                "[" + question("q1", "Stem", FOUR_OPTIONS, "A") + "]"));
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertTrue(report.errors.toString(), report.errors.isEmpty());
        assertFalse(report.warnings.isEmpty());
    }

    @Test
    public void missingSchemaVersionIsRejected() {
        String json = "{\"source_type\":\"USER_IMPORTED\",\"papers\":[]}";
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertTrue(report.errors.get(0).contains("schema_version"));
    }

    @Test
    public void badAnswerLetterSkipsOnlyThatQuestion() {
        String json = document("USER_IMPORTED", "USER_PROVIDED", paper("p",
                "[" + question("q1", "Good", FOUR_OPTIONS, "A") + ","
                        + question("q2", "Bad", FOUR_OPTIONS, "E") + "]"));
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertEquals(1, report.questionCount);
        assertEquals("q1", report.papers.get(0).sections.get(0).questions.get(0).id);
        assertTrue(report.errors.toString().contains("答案必须是 A/B/C/D"));
    }

    @Test
    public void wrongOptionCountSkipsTheQuestion() {
        String json = document("USER_IMPORTED", "USER_PROVIDED", paper("p",
                "[" + question("q1", "Stem", "[\"a\",\"b\",\"c\"]", "A") + "]"));
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertTrue(report.isEmpty());
        assertTrue(report.errors.toString().contains("4 个选项"));
    }

    @Test
    public void duplicatePaperIdInsideOneFileIsRejected() {
        String one = "{\"id\":\"dup\",\"system_id\":\"CET4\",\"title\":\"A\",\"duration_min\":30,"
                + "\"sections\":[{\"id\":\"s1\",\"questions\":["
                + question("q1", "Stem", FOUR_OPTIONS, "A") + "]}]}";
        String json = document("USER_IMPORTED", "USER_PROVIDED", "[" + one + "," + one + "]");
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertEquals(1, report.papers.size());
        assertTrue(report.errors.toString().contains("重复"));
    }

    @Test
    public void emptyOrBrokenJsonIsReportedNotThrown() {
        assertTrue(ExamPaperImport.parse("").hasErrors());
        assertTrue(ExamPaperImport.parse("   ").hasErrors());
        assertTrue(ExamPaperImport.parse("not json at all").hasErrors());
        assertTrue(ExamPaperImport.parse("[]").hasErrors());
        assertTrue(ExamPaperImport.parse(null).hasErrors());
    }

    @Test
    public void emptyPapersArrayIsRejected() {
        ExamPaperImport.Report report = ExamPaperImport.parse(
                document("USER_IMPORTED", "USER_PROVIDED", "[]"));
        assertTrue(report.isEmpty());
        assertTrue(report.errors.toString().contains("papers"));
    }

    @Test
    public void paperWithoutValidQuestionsIsSkipped() {
        String json = document("USER_IMPORTED", "USER_PROVIDED",
                "[{\"id\":\"p\",\"system_id\":\"CET4\",\"title\":\"A\",\"sections\":[]}]");
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertTrue(report.isEmpty());
        assertTrue(report.errors.toString().contains("sections"));
    }

    @Test
    public void missingDurationDefaultsToSixtyMinutesWithWarning() {
        String json = document("USER_IMPORTED", "USER_PROVIDED",
                "[{\"id\":\"p\",\"system_id\":\"CET4\",\"title\":\"A\",\"sections\":[{\"id\":\"s1\","
                        + "\"questions\":[" + question("q1", "Stem", FOUR_OPTIONS, "A") + "]}]}]");
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertEquals(60, report.papers.get(0).durationMin);
        assertTrue(report.warnings.toString().contains("60 分钟"));
    }

    @Test
    public void provenanceIsAppendedWithoutBreakingDeserialisation() {
        String json = document("OPEN_LICENSED", "CC BY 4.0", paper("p",
                "[" + question("q1", "Stem", FOUR_OPTIONS, "A") + "]"));
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        Gson gson = new Gson();
        String payload = ExamPaperImport.withProvenance(
                gson.toJson(report.papers.get(0)), report, 1735689600000L);

        JsonObject payloadNode = JsonParser.parseString(payload).getAsJsonObject();
        JsonObject provenance = payloadNode.getAsJsonObject("provenance");
        assertEquals("OPEN_LICENSED", provenance.get("source_type").getAsString());
        assertEquals("CC BY 4.0", provenance.get("license").getAsString());
        assertEquals("LICENSE_DECLARED", provenance.get("verification_status").getAsString());
        assertEquals(1735689600000L, provenance.get("imported_at").getAsLong());

        // The extra sibling must be invisible to the normal reader path.
        com.myapp.myapplication.data.remote.dto.ExamDtos.PaperPayload reread =
                gson.fromJson(payload, com.myapp.myapplication.data.remote.dto.ExamDtos.PaperPayload.class);
        assertEquals("p", reread.id);
        assertEquals(1, reread.sections.get(0).questions.size());
    }

    @Test
    public void userImportedWithoutLicenseIsMarkedUserProvided() {
        String json = document("USER_IMPORTED", "", paper("p",
                "[" + question("q1", "Stem", FOUR_OPTIONS, "A") + "]"));
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        String payload = ExamPaperImport.withProvenance(
                new Gson().toJson(report.papers.get(0)), report, 1L);
        JsonObject provenance = JsonParser.parseString(payload).getAsJsonObject()
                .getAsJsonObject("provenance");
        assertEquals("USER_PROVIDED", provenance.get("verification_status").getAsString());
    }

    @Test
    public void summaryDescribesWhatHappened() {
        String json = document("USER_IMPORTED", "USER_PROVIDED", paper("p",
                "[" + question("q1", "Stem", FOUR_OPTIONS, "A") + "]"));
        String summary = ExamPaperImport.parse(json).summary();
        assertTrue(summary.contains("1 套试卷"));
        assertTrue(summary.contains("1 道题目"));
    }

    /**
     * The documented example is parsed for real, so `resources/exams/import_schema.md` cannot drift
     * away from the code it describes. If someone edits the schema without updating the example,
     * this test is what breaks.
     */
    @Test
    public void documentedExampleFileParsesCleanly() throws Exception {
        java.io.File example = null;
        for (String candidate : new String[]{
                "../resources/exams/examples/user-cet4-sample.json",
                "resources/exams/examples/user-cet4-sample.json"}) {
            java.io.File file = new java.io.File(candidate);
            if (file.isFile()) {
                example = file;
                break;
            }
        }
        assertTrue("找不到 resources/exams/examples/user-cet4-sample.json", example != null);

        String json = new String(java.nio.file.Files.readAllBytes(example.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        ExamPaperImport.Report report = ExamPaperImport.parse(json);
        assertTrue(report.errors.toString(), report.errors.isEmpty());
        assertEquals(1, report.papers.size());
        assertEquals(4, report.questionCount);
        assertEquals("USER_IMPORTED", report.papers.get(0).sourceType);
        assertEquals(2, report.papers.get(0).sections.size());

        com.myapp.myapplication.data.remote.dto.ExamDtos.QuestionPayload firstQuestion =
                report.papers.get(0).sections.get(0).questions.get(0);
        // The example mixes bare and prefixed options on purpose: both must end up normalised.
        assertEquals("A. allow", firstQuestion.options.get(0));
        assertEquals("PRACTICE_KEY", firstQuestion.answerStatus);
        assertEquals("A. anxious", report.papers.get(0).sections.get(0).questions.get(1).options.get(0));
    }
}
