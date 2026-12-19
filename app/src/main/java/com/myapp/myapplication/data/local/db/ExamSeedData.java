package com.myapp.myapplication.data.local.db;

import com.google.gson.Gson;
import com.myapp.myapplication.data.local.dao.ExamDao;
import com.myapp.myapplication.data.local.entity.ExamPaperEntity;
import com.myapp.myapplication.data.remote.dto.ExamDtos;

import java.util.Arrays;
import java.util.Collections;

/**
 * Seeds structural sample practice papers (clearly tagged AI_PRACTICE, never claiming to be official past papers).
 */
public final class ExamSeedData {

    private ExamSeedData() {
    }

    public static void seedIfEmpty(AppDatabase db) {
        synchronized (SeedLock.LOCK) {
            for (int attempt = 0; ; attempt++) {
                try {
                    seedOnce(db);
                    return;
                } catch (android.database.sqlite.SQLiteException busy) {
                    // A concurrent writer (first-run vocabulary import) can still own the
                    // write lock briefly; one short retry is enough for a seed.
                    if (attempt >= 2) {
                        throw busy;
                    }
                    try {
                        Thread.sleep(150L * (attempt + 1));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }
    }

    private static void seedOnce(AppDatabase db) {
        ExamDao dao = db.examDao();
        if (dao.countPapersSync() > 0) {
            return;
        }
        Gson gson = new Gson();
        long now = System.currentTimeMillis();

        // 1. Kaoyan-1 Sample Practice Paper
        ExamDtos.PaperPayload kyPaper = new ExamDtos.PaperPayload();
        kyPaper.id = "sample-ky1-2025";
        kyPaper.systemId = "KAOYAN_1";
        kyPaper.year = 2025;
        kyPaper.month = 12;
        kyPaper.paperNo = 1;
        kyPaper.title = "考研英语（一）结构示例练习卷（AI 模拟结构）";
        kyPaper.sourceType = "AI_PRACTICE";
        kyPaper.durationMin = 180;
        kyPaper.totalScore = 100.0;

        ExamDtos.SectionPayload kySec1 = new ExamDtos.SectionPayload();
        kySec1.id = "sec-ky-reading";
        kySec1.sectionType = "READING";
        kySec1.title = "Part A 阅读理解示例";
        kySec1.sectionOrder = 1;
        kySec1.timeLimitMin = 20;
        kySec1.passageText = "In an era of rapid technological shifts, a resilient academic paradigm is essential to address subtle challenges in lifelong learning. While some critics remain ambiguous about digital tools, empirical studies confirm that spaced repetition can significantly mitigate forgetting and make mastery feasible.";

        ExamDtos.QuestionPayload kyQ1 = new ExamDtos.QuestionPayload();
        kyQ1.id = "q-ky-1";
        kyQ1.questionNo = 1;
        kyQ1.questionType = "SINGLE_CHOICE";
        kyQ1.stem = "According to the passage, the word 'address' in sentence 1 is closest in meaning to:";
        kyQ1.score = 2.0;
        kyQ1.options = Arrays.asList("A. Write down an email", "B. Deal with or tackle", "C. Deliver a speech to", "D. Postpone indefinitely");
        kyQ1.correctAnswer = "B";
        kyQ1.answerStatus = "PRACTICE_KEY";
        kyQ1.officialAnalysis = "address challenges 意为“应对/解决挑战”。";

        ExamDtos.QuestionPayload kyQ2 = new ExamDtos.QuestionPayload();
        kyQ2.id = "q-ky-2";
        kyQ2.questionNo = 2;
        kyQ2.questionType = "SINGLE_CHOICE";
        kyQ2.stem = "What do empirical studies show about spaced repetition?";
        kyQ2.score = 2.0;
        kyQ2.options = Arrays.asList("A. It compromises long-term memory", "B. It makes mastery unfeasible", "C. It helps reduce forgetting", "D. It replaces academic paradigms");
        kyQ2.correctAnswer = "C";
        kyQ2.answerStatus = "PRACTICE_KEY";
        kyQ2.officialAnalysis = "原文明确指出 spaced repetition can significantly mitigate forgetting（缓解遗忘）。";

        kySec1.questions = Arrays.asList(kyQ1, kyQ2);
        kyPaper.sections = Collections.singletonList(kySec1);

        dao.insertPaper(new ExamPaperEntity(
                kyPaper.id, kyPaper.systemId, kyPaper.year, kyPaper.month, kyPaper.paperNo,
                kyPaper.title, kyPaper.sourceType, kyPaper.durationMin, kyPaper.totalScore,
                gson.toJson(kyPaper), false, now
        ));

        // 2. CET-4 Sample Practice Paper
        ExamDtos.PaperPayload cet4Paper = new ExamDtos.PaperPayload();
        cet4Paper.id = "sample-cet4-2025";
        cet4Paper.systemId = "CET4";
        cet4Paper.year = 2025;
        cet4Paper.month = 6;
        cet4Paper.paperNo = 1;
        cet4Paper.title = "CET-4 四级结构示例练习卷（AI 模拟结构）";
        cet4Paper.sourceType = "AI_PRACTICE";
        cet4Paper.durationMin = 125;
        cet4Paper.totalScore = 710.0;

        ExamDtos.SectionPayload cetSec = new ExamDtos.SectionPayload();
        cetSec.id = "sec-cet4-reading";
        cetSec.sectionType = "READING";
        cetSec.title = "仔细阅读示例";
        cetSec.sectionOrder = 1;
        cetSec.timeLimitMin = 15;
        cetSec.passageText = "Organizations should never compromise user privacy when they exploit new data technologies. Instead, establishing a feasible governance framework helps build public trust.";

        ExamDtos.QuestionPayload cetQ1 = new ExamDtos.QuestionPayload();
        cetQ1.id = "q-cet4-1";
        cetQ1.questionNo = 1;
        cetQ1.questionType = "SINGLE_CHOICE";
        cetQ1.stem = "What does the author advise organizations to avoid?";
        cetQ1.score = 14.2;
        cetQ1.options = Arrays.asList("A. Building public trust", "B. Exploiting new technologies", "C. Harming user privacy", "D. Creating a framework");
        cetQ1.correctAnswer = "C";
        cetQ1.answerStatus = "PRACTICE_KEY";
        cetQ1.officialAnalysis = "compromise user privacy 在此处意为“损害/危及用户隐私”。";

        cetSec.questions = Collections.singletonList(cetQ1);
        cet4Paper.sections = Collections.singletonList(cetSec);

        dao.insertPaper(new ExamPaperEntity(
                cet4Paper.id, cet4Paper.systemId, cet4Paper.year, cet4Paper.month, cet4Paper.paperNo,
                cet4Paper.title, cet4Paper.sourceType, cet4Paper.durationMin, cet4Paper.totalScore,
                gson.toJson(cet4Paper), false, now
        ));
    }
}
