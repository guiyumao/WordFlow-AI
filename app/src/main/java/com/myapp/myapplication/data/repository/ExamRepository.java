package com.myapp.myapplication.data.repository;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.core.plan.StudyTaskType;
import com.myapp.myapplication.core.exam.ExamPaperImport;
import com.myapp.myapplication.core.exam.ExamSourceType;
import com.myapp.myapplication.core.network.ApiResponse;
import com.myapp.myapplication.core.network.RetrofitClient;
import com.myapp.myapplication.data.local.dao.ExamDao;
import com.myapp.myapplication.data.local.dao.UserWordProgressDao;
import com.myapp.myapplication.data.local.dao.WordDao;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.db.ExamOriginalPapers;
import com.myapp.myapplication.data.local.db.ExamSeedData;
import com.myapp.myapplication.data.local.entity.ExamAttemptEntity;
import com.myapp.myapplication.data.local.entity.ExamPaperEntity;
import com.myapp.myapplication.data.local.entity.UserWordProgressEntity;
import com.myapp.myapplication.data.local.entity.WrongQuestionEntity;
import com.myapp.myapplication.data.remote.api.WordFlowApiService;
import com.myapp.myapplication.data.remote.dto.AiDtos;
import com.myapp.myapplication.data.remote.dto.ExamDtos;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Response;

/**
 * Offline-first repository for exam papers, crash-recoverable attempts, wrong questions, and vocab linkage.
 */
public class ExamRepository {

    public static class SessionQuestion {
        public final String paperId;
        public final String systemId;
        public final int year;
        public final String sectionType;
        public final String passageText;
        public final String sectionId;
        public final int sectionTimeSec;
        public final ExamDtos.QuestionPayload question;

        public SessionQuestion(String paperId, String systemId, int year,
                               String sectionType, String passageText, ExamDtos.QuestionPayload question) {
            this(paperId, systemId, year, sectionType, passageText, question, null, 0);
        }

        private SessionQuestion(String paperId, String systemId, int year, String sectionType,
                                String passageText, ExamDtos.QuestionPayload question,
                                String sectionId, int sectionTimeSec) {
            this.paperId = paperId;
            this.systemId = systemId;
            this.year = year;
            this.sectionType = sectionType;
            this.passageText = passageText;
            this.question = question;
            this.sectionId = sectionId;
            this.sectionTimeSec = sectionTimeSec;
        }
    }

    public interface SessionCallback {
        void onReady(ExamAttemptEntity attempt, List<SessionQuestion> questions);
    }

    public interface LookupCallback {
        void onResult(String title, String body, String verifiedContext);
    }

    private static final Type SESSION_QUESTIONS_TYPE = new TypeToken<List<SessionQuestion>>() {}.getType();

    private final AppDatabase database;
    private final ExamDao examDao;
    private final WordDao wordDao;
    private final UserWordProgressDao progressDao;
    private final AppExecutors executors;
    private final Gson gson = new Gson();
    /** Used to feed exam work back into the daily plan; constructed lazily over the same DAOs. */
    private final StudyPlanRepository studyPlanRepository;

    public ExamRepository(AppDatabase database, AppExecutors executors) {
        this.database = database;
        this.examDao = database.examDao();
        this.wordDao = database.wordDao();
        this.progressDao = database.userWordProgressDao();
        this.executors = executors;
        this.studyPlanRepository = new StudyPlanRepository(database, executors);
    }

    public void ensureSeeded() {
        executors.diskIO().execute(() -> {
            ExamSeedData.seedIfEmpty(database);
            // Original practice papers are added per-id so an existing installation picks them up
            // without touching the two structural samples or any recorded attempt.
            ExamOriginalPapers.seedIfMissing(database);
        });
    }

    public LiveData<List<ExamPaperEntity>> observePapers(String systemId) {
        return examDao.observePapers(systemId == null ? "" : systemId);
    }

    public LiveData<List<WrongQuestionEntity>> observeWrongQuestions(String systemId, boolean onlyUnresolved) {
        return examDao.observeWrongQuestions(systemId == null ? "" : systemId, onlyUnresolved ? 1 : 0);
    }

    public LiveData<Integer> observeUnresolvedWrongCount() {
        return examDao.observeUnresolvedWrongCount();
    }

    public LiveData<Integer> observeCompletedAttemptCount() {
        return examDao.observeCompletedAttemptCount();
    }

    public LiveData<ExamPaperEntity> observePaper(String paperId) {
        return examDao.observePaper(paperId);
    }

    public LiveData<List<ExamAttemptEntity>> observePaperAttempts(String paperId) {
        return examDao.observePaperAttempts(paperId);
    }

    public void checkInProgressAttempt(SessionCallback callback) {
        resumeAttempt(null, callback);
    }

    public void resumeAttempt(String attemptId, SessionCallback callback) {
        executors.diskIO().execute(() -> {
            ExamAttemptEntity attempt = attemptId == null ? examDao.getLatestInProgressAttemptSync()
                    : examDao.getAttemptSync(attemptId);
            if (attempt == null || !ExamAttemptEntity.STATUS_IN_PROGRESS.equals(attempt.status)) {
                executors.mainThread().execute(() -> callback.onReady(null, Collections.emptyList()));
                return;
            }
            List<SessionQuestion> list = loadQuestionsForAttemptSync(attempt);
            executors.mainThread().execute(() -> callback.onReady(attempt, list));
        });
    }

    public void startAttempt(String attemptId, String paperId, String mode,
                             String sectionFilter, String systemFilter, SessionCallback callback) {
        executors.diskIO().execute(() -> {
            ExamAttemptEntity saved = examDao.getAttemptSync(attemptId);
            if (saved != null) {
                boolean active = ExamAttemptEntity.STATUS_IN_PROGRESS.equals(saved.status);
                List<SessionQuestion> list = active ? loadQuestionsForAttemptSync(saved) : Collections.emptyList();
                executors.mainThread().execute(() -> callback.onReady(active ? saved : null, list));
                return;
            }
            List<SessionQuestion> questions = new ArrayList<>();
            int durationMin = 60;

            if ("WRONG_RETRY".equals(mode)) {
                List<WrongQuestionEntity> wrongs = examDao.getUnresolvedWrongQuestionsSync();
                for (WrongQuestionEntity w : wrongs) {
                    ExamDtos.QuestionPayload qp = new ExamDtos.QuestionPayload();
                    qp.id = w.questionId;
                    qp.questionNo = questions.size() + 1;
                    qp.questionType = w.questionType;
                    qp.stem = w.stem;
                    qp.score = 2.0;
                    Type listType = new TypeToken<List<String>>() {}.getType();
                    qp.options = gson.fromJson(w.optionsJson, listType);
                    qp.correctAnswer = w.correctAnswer;
                    qp.answerStatus = w.answerStatus;
                    questions.add(new SessionQuestion(w.paperId, w.systemId, w.paperYear, w.questionType, w.passage, qp));
                }
            } else if ("RANDOM".equals(mode) || "SECTION".equals(mode)) {
                List<ExamPaperEntity> papers = examDao.getPapersSync(systemFilter == null ? "" : systemFilter);
                for (ExamPaperEntity p : papers) {
                    ExamDtos.PaperPayload payload = gson.fromJson(p.payloadJson, ExamDtos.PaperPayload.class);
                    if (payload == null || payload.sections == null) continue;
                    for (ExamDtos.SectionPayload sec : payload.sections) {
                        if ("SECTION".equals(mode) && sectionFilter != null && !sectionFilter.isEmpty()
                                && !sectionFilter.equalsIgnoreCase(sec.sectionType)) {
                            continue;
                        }
                        if (sec.questions == null) continue;
                        for (ExamDtos.QuestionPayload q : sec.questions) {
                            questions.add(makeQuestion(p, sec, q));
                        }
                    }
                }
                if ("RANDOM".equals(mode)) {
                    Collections.shuffle(questions);
                    if (questions.size() > 10) {
                        questions = new ArrayList<>(questions.subList(0, 10));
                    }
                }
            } else {
                ExamPaperEntity paper = examDao.getPaperSync(paperId);
                if (paper != null) {
                    durationMin = paper.durationMin;
                    ExamDtos.PaperPayload payload = gson.fromJson(paper.payloadJson, ExamDtos.PaperPayload.class);
                    if (payload != null && payload.sections != null) {
                        for (ExamDtos.SectionPayload sec : payload.sections) {
                            if (sec.questions == null) continue;
                            for (ExamDtos.QuestionPayload q : sec.questions) {
                                questions.add(makeQuestion(paper, sec, q));
                            }
                        }
                    }
                }
            }

            if (questions.isEmpty()) {
                executors.mainThread().execute(() -> callback.onReady(null, Collections.emptyList()));
                return;
            }
            long now = System.currentTimeMillis();
            ExamAttemptEntity attempt = new ExamAttemptEntity(
                    attemptId,
                    paperId,
                    mode,
                    ExamAttemptEntity.STATUS_IN_PROGRESS,
                    0.0,
                    0.0,
                    0,
                    ExamAttemptEntity.MODE_PAPER_PRACTICE.equals(mode) ? 0 : durationMin * 60,
                    "{}",
                    now,
                    0L,
                    1
            );
            attempt.questionsJson = gson.toJson(questions, SESSION_QUESTIONS_TYPE);
            examDao.upsertAttempt(attempt);

            List<SessionQuestion> finalQuestions = questions;
            executors.mainThread().execute(() -> callback.onReady(attempt, finalQuestions));
        });
    }

    private List<SessionQuestion> loadQuestionsForAttemptSync(ExamAttemptEntity attempt) {
        if (attempt.questionsJson != null) {
            List<SessionQuestion> saved = gson.fromJson(attempt.questionsJson, SESSION_QUESTIONS_TYPE);
            if (saved != null) {
                return saved;
            }
        }
        if ("WRONG_RETRY".equals(attempt.mode)) {
            List<SessionQuestion> list = new ArrayList<>();
            for (WrongQuestionEntity w : examDao.getUnresolvedWrongQuestionsSync()) {
                ExamDtos.QuestionPayload qp = new ExamDtos.QuestionPayload();
                qp.id = w.questionId;
                qp.questionNo = list.size() + 1;
                qp.questionType = w.questionType;
                qp.stem = w.stem;
                qp.score = 2.0;
                Type listType = new TypeToken<List<String>>() {}.getType();
                qp.options = gson.fromJson(w.optionsJson, listType);
                qp.correctAnswer = w.correctAnswer;
                qp.answerStatus = w.answerStatus;
                list.add(new SessionQuestion(w.paperId, w.systemId, w.paperYear, w.questionType, w.passage, qp));
            }
            return list;
        }
        List<SessionQuestion> list = new ArrayList<>();
        if (attempt.paperId != null && !attempt.paperId.isEmpty()) {
            ExamPaperEntity paper = examDao.getPaperSync(attempt.paperId);
            if (paper != null) {
                ExamDtos.PaperPayload payload = gson.fromJson(paper.payloadJson, ExamDtos.PaperPayload.class);
                if (payload != null && payload.sections != null) {
                    for (ExamDtos.SectionPayload sec : payload.sections) {
                        if (sec.questions == null) continue;
                        for (ExamDtos.QuestionPayload q : sec.questions) {
                            list.add(makeQuestion(paper, sec, q));
                        }
                    }
                }
            }
        }
        return list;
    }

    private SessionQuestion makeQuestion(ExamPaperEntity paper, ExamDtos.SectionPayload section,
                                         ExamDtos.QuestionPayload question) {
        if (("sample-ky1-2025".equals(paper.id) || "sample-cet4-2025".equals(paper.id))
                && "OFFICIAL_VERIFIED".equals(question.answerStatus)) {
            question.answerStatus = "PRACTICE_KEY";
        }
        normalizeAnswerStatus(paper.sourceType, question);
        String sectionId = section.id == null ? paper.id + ":" + section.sectionOrder : section.id;
        int seconds = Math.max(0, Math.min(section.timeLimitMin, 1440)) * 60;
        return new SessionQuestion(paper.id, paper.systemId, paper.year, section.sectionType, section.passageText,
                question, sectionId, seconds);
    }

    private void normalizeAnswerStatus(String source, ExamDtos.QuestionPayload question) {
        com.myapp.myapplication.core.exam.ExamSourceType type =
                com.myapp.myapplication.core.exam.ExamSourceType.fromStored(source);
        boolean verifiedAllowed = type.allowsVerifiedAnswers();
        boolean practiceAllowed = type.allowsPracticeKey();
        if (question.correctAnswer == null || question.correctAnswer.trim().isEmpty()
                || question.answerStatus == null
                || ("OFFICIAL_VERIFIED".equals(question.answerStatus) && !verifiedAllowed)
                || ("PRACTICE_KEY".equals(question.answerStatus) && !practiceAllowed)) {
            question.answerStatus = "UNVERIFIED";
        }
    }

    public void saveProgress(ExamAttemptEntity attempt, Map<String, String> answers, int elapsedSec,
                             int remainingSec, int questionIndex, Map<String, Integer> sectionTimes) {
        Map<String, String> snapshot = new HashMap<>(answers);
        Map<String, Integer> sectionSnapshot = new HashMap<>(sectionTimes);
        executors.diskIO().execute(() -> examDao.saveAttemptProgress(attempt.id, gson.toJson(snapshot),
                elapsedSec, remainingSec, questionIndex, gson.toJson(sectionSnapshot)));
    }

    public void submitAttempt(ExamAttemptEntity attempt, List<SessionQuestion> questions,
                              Map<String, String> answers, int elapsedSec, Runnable onDone) {
        Map<String, String> snapshot = new HashMap<>(answers);
        executors.diskIO().execute(() -> {
            database.runInTransaction(() -> storeSubmission(attempt, questions, snapshot, elapsedSec));
            executors.mainThread().execute(onDone);
        });
    }

    private void storeSubmission(ExamAttemptEntity attempt, List<SessionQuestion> questions,
                                 Map<String, String> answers, int elapsedSec) {
            ExamAttemptEntity persisted = examDao.getAttemptSync(attempt.id);
            if (persisted == null || ExamAttemptEntity.STATUS_SUBMITTED.equals(persisted.status)) {
                return;
            }
            double objScore = 0.0;
            long now = System.currentTimeMillis();

            for (SessionQuestion sq : questions) {
                String qid = sq.question.id;
                String userAns = answers.getOrDefault(qid, "").trim();
                String correct = sq.question.correctAnswer != null ? sq.question.correctAnswer.trim() : "";

                if (!"SUBJECTIVE".equalsIgnoreCase(sq.question.questionType) && !correct.isEmpty()
                        && ("PRACTICE_KEY".equals(sq.question.answerStatus) || "OFFICIAL_VERIFIED".equals(sq.question.answerStatus))) {
                    boolean isCorrect = userAns.equalsIgnoreCase(correct);
                    if (isCorrect) {
                        objScore += sq.question.score;
                        WrongQuestionEntity existing = examDao.getWrongQuestionSync(qid);
                        if (existing != null) {
                            examDao.setWrongResolved(qid, true, now);
                        }
                    } else if (!userAns.isEmpty()) {
                        WrongQuestionEntity existing = examDao.getWrongQuestionSync(qid);
                        if (existing != null) {
                            existing.wrongCount += 1;
                            existing.lastUserAnswer = userAns;
                            existing.isResolved = false;
                            existing.updatedAt = Math.max(now, existing.updatedAt + 1);
                            existing.syncStatus = 1;
                            examDao.upsertWrongQuestion(existing);
                        } else {
                            examDao.upsertWrongQuestion(new WrongQuestionEntity(
                                    qid, sq.paperId, sq.systemId, sq.year, sq.question.questionType,
                                    sq.question.stem, sq.passageText, gson.toJson(sq.question.options),
                                    correct, sq.question.answerStatus, 1, userAns, "", false, false, now
                            ));
                        }
                    }
                }
            }

            attempt.status = ExamAttemptEntity.STATUS_SUBMITTED;
            attempt.objectiveScore = objScore;
            attempt.elapsedSec = elapsedSec;
            attempt.answersJson = gson.toJson(answers);
            attempt.remainingSec = persisted.remainingSec;
            attempt.questionIndex = persisted.questionIndex;
            attempt.sectionTimesJson = persisted.sectionTimesJson;
            attempt.submittedAt = now;
            attempt.syncStatus = 1;
            examDao.upsertAttempt(attempt);

            if (attempt.paperId != null && !attempt.paperId.isEmpty()
                    && ExamAttemptEntity.MODE_FULL_EXAM.equals(attempt.mode)) {
                examDao.markPaperCompleted(attempt.paperId);
            }
    }

    public LiveData<Resource<ExamDtos.ExplainResponse>> explainQuestion(ExamDtos.ExplainRequest request) {
        MutableLiveData<Resource<ExamDtos.ExplainResponse>> live = new MutableLiveData<>();
        live.setValue(Resource.loading(null));
        executors.networkIO().execute(() -> {
            try {
                WordFlowApiService api = RetrofitClient.createService(
                        database.userSettingDao(), WordFlowApiService.class
                );
                Response<ApiResponse<ExamDtos.ExplainResponse>> resp = api.explainExamQuestion(request).execute();
                if (resp.isSuccessful() && resp.body() != null && resp.body().code == 0 && resp.body().data != null) {
                    ExamDtos.ExplainResponse data = resp.body().data;
                    if (Boolean.FALSE.equals(data.isPreview) && data.solvingTipsZh != null) {
                        examDao.updateAiDiagnosis(request.questionId, data.solvingTipsZh, System.currentTimeMillis());
                    }
                    live.postValue(Resource.success(data));
                } else {
                    live.postValue(Resource.error("AI 解析失败: HTTP " + resp.code(), null));
                }
            } catch (Exception e) {
                live.postValue(Resource.error("无法连接后端服务 (" + e.getMessage() + ")", null));
            }
        });
        return live;
    }

    public LiveData<Resource<ExamDtos.PaperPayload>> previewPaper(
            String filename, String systemId, Callable<InputStream> open) {
        MutableLiveData<Resource<ExamDtos.PaperPayload>> live = new MutableLiveData<>(Resource.loading(null));
        executors.networkIO().execute(() -> {
            try (InputStream stream = open.call()) {
                if (stream == null) {
                    throw new IllegalArgumentException("无法打开文件");
                }
                ByteArrayOutputStream file = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int read;
                while ((read = stream.read(chunk)) != -1) {
                    if (file.size() + read > 16 * 1024 * 1024) {
                        throw new IllegalArgumentException("试卷文件最大为 16 MB");
                    }
                    file.write(chunk, 0, read);
                }
                ExamDtos.PaperPayload payload;
                String extension = filename.toLowerCase(Locale.ROOT);
                if (extension.endsWith(".json")) {
                    String json = new String(file.toByteArray(), StandardCharsets.UTF_8);
                    payload = gson.fromJson(json.startsWith("\uFEFF") ? json.substring(1) : json,
                            ExamDtos.PaperPayload.class);
                } else if (extension.endsWith(".pdf") || extension.endsWith(".docx")) {
                    payload = previewDocument(filename, file.toByteArray(), systemId);
                } else {
                    throw new IllegalArgumentException("请选择 JSON、PDF 或 DOCX 文件");
                }
                validatePaper(payload, filename, systemId);
                live.postValue(Resource.success(payload));
            } catch (IllegalArgumentException error) {
                live.postValue(Resource.error("导入失败：" + error.getMessage(), null));
            } catch (Exception error) {
                live.postValue(Resource.error("无法读取试卷。请检查文件，PDF 和 Word 需要连接后端。", null));
            }
        });
        return live;
    }

    private ExamDtos.PaperPayload previewDocument(String filename, byte[] bytes, String systemId)
            throws java.io.IOException {
        var api = RetrofitClient.createService(database.userSettingDao(), WordFlowApiService.class);
        MediaType text = MediaType.parse("text/plain");
        var upload = MultipartBody.Part.createFormData("file", filename,
                RequestBody.create(bytes, MediaType.parse("application/octet-stream")));
        var response = api.importExamPaper(upload, RequestBody.create(systemId, text), RequestBody.create("0", text),
                RequestBody.create(filename, text), RequestBody.create("true", text)).execute();
        if (response.isSuccessful() && response.body() != null && response.body().data != null) {
            return response.body().data.paper;
        }
        try (var body = response.errorBody()) {
            if (body != null) {
                var error = gson.fromJson(body.charStream(), ApiResponse.class);
                if (error != null && error.message != null) {
                    throw new IllegalArgumentException(error.message);
                }
            }
        }
        throw new IllegalArgumentException("后端暂时无法解析该文档");
    }

    private void validatePaper(ExamDtos.PaperPayload paper, String filename, String systemId) {
        if (paper == null || paper.sections == null || paper.sections.isEmpty()) {
            throw new IllegalArgumentException("试卷缺少章节");
        }
        if (paper.id == null || paper.id.trim().isEmpty()) paper.id = UUID.randomUUID().toString();
        if (paper.systemId == null || paper.systemId.trim().isEmpty()) paper.systemId = systemId;
        if (paper.title == null || paper.title.trim().isEmpty()) paper.title = filename;
        // A file may never promote itself. Before v14 a JSON payload claiming
        // OFFICIAL_PAST_PAPER kept that claim through validation, which unlocked
        // OFFICIAL_VERIFIED answers on content nobody had checked.
        ExamSourceType declared = ExamSourceType.fromStored(paper.sourceType);
        switch (declared) {
            case USER_IMPORTED:
            case OPEN_LICENSED:
            case ORIGINAL_MOCK:
                break;
            case STRUCTURAL_DEMO:
                // The backend document parser returns AI_PRACTICE; its answers are extracted by a
                // model, so they are labelled AI_GENERATED rather than presented as user content.
                declared = ExamSourceType.AI_GENERATED;
                break;
            case VERIFIED_OFFICIAL:
            case AI_GENERATED:
            default:
                declared = ExamSourceType.USER_IMPORTED;
                break;
        }
        paper.sourceType = declared.name();
        Set<String> ids = new HashSet<>();
        for (var section : paper.sections) {
            if (section == null || section.questions == null) {
                throw new IllegalArgumentException("章节缺少题目列表");
            }
            for (var question : section.questions) {
                if (question == null || question.stem == null || question.stem.trim().isEmpty()
                        || !Double.isFinite(question.score) || question.score < 0) {
                    throw new IllegalArgumentException("存在无题干或分值无效的题目");
                }
                if (question.id == null || question.id.trim().isEmpty()) question.id = UUID.randomUUID().toString();
                if (!ids.add(question.id)) {
                    throw new IllegalArgumentException("存在重复题目编号");
                }
                normalizeAnswerStatus(paper.sourceType, question);
            }
        }
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("未读取到题目");
        }
    }

    public void confirmPaperImport(ExamDtos.PaperPayload paper, Runnable onSaved) {
        executors.diskIO().execute(() -> {
            ExamPaperEntity prior = examDao.getPaperSync(paper.id);
            ExamPaperEntity entity = new ExamPaperEntity(paper.id, paper.systemId, paper.year, paper.month,
                    paper.paperNo, paper.title, paper.sourceType, paper.durationMin > 0 ? paper.durationMin : 60,
                    paper.totalScore, gson.toJson(paper), prior != null && prior.isCompleted, System.currentTimeMillis());
            examDao.insertPaper(entity);
            executors.mainThread().execute(onSaved);
        });
    }

    /**
     * Imports the standard JSON bundle described by {@link ExamPaperImport}.
     *
     * <p>Unlike {@link #previewPaper}, which accepts a single payload, this path can carry a whole
     * set of papers together with their provenance. Papers whose id already exists are skipped
     * rather than replaced: overwriting a paper would silently invalidate the learner's attempt
     * history and wrong-question records that point at its question ids.</p>
     */
    public LiveData<Resource<ExamPaperImport.Report>> importPapers(Callable<InputStream> open) {
        MutableLiveData<Resource<ExamPaperImport.Report>> live =
                new MutableLiveData<>(Resource.loading(null));
        executors.diskIO().execute(() -> {
            try (InputStream stream = open.call()) {
                if (stream == null) {
                    throw new IllegalArgumentException("无法打开文件");
                }
                ByteArrayOutputStream file = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int read;
                while ((read = stream.read(chunk)) != -1) {
                    if (file.size() + read > 16 * 1024 * 1024) {
                        throw new IllegalArgumentException("试卷文件最大为 16 MB");
                    }
                    file.write(chunk, 0, read);
                }
                String json = new String(file.toByteArray(), StandardCharsets.UTF_8);
                if (json.startsWith("\uFEFF")) {
                    json = json.substring(1);
                }
                ExamPaperImport.Report report = ExamPaperImport.parse(json, gson);
                if (report.isEmpty()) {
                    String message = report.errors.isEmpty()
                            ? "没有可导入的试卷" : report.errors.get(0);
                    live.postValue(Resource.error("导入失败：" + message, null));
                    return;
                }
                long now = System.currentTimeMillis();
                List<ExamDtos.PaperPayload> stored = new ArrayList<>();
                for (ExamDtos.PaperPayload paper : report.papers) {
                    if (examDao.paperExists(paper.id)) {
                        report.errors.add("试卷「" + paper.title + "」已存在，已跳过（不会覆盖做题记录）");
                        continue;
                    }
                    String payload = ExamPaperImport.withProvenance(gson.toJson(paper), report, now);
                    examDao.insertPaper(new ExamPaperEntity(paper.id, paper.systemId, paper.year,
                            paper.month, paper.paperNo, paper.title, paper.sourceType,
                            paper.durationMin, paper.totalScore, payload, false,
                            now));
                    stored.add(paper);
                }
                report.papers.clear();
                report.papers.addAll(stored);
                if (report.papers.isEmpty()) {
                    live.postValue(Resource.error("导入失败：文件中的试卷都未能写入", report));
                } else {
                    live.postValue(Resource.success(report));
                }
            } catch (IllegalArgumentException error) {
                live.postValue(Resource.error("导入失败：" + error.getMessage(), null));
            } catch (Exception error) {
                live.postValue(Resource.error("无法读取试卷文件", null));
            }
        });
        return live;
    }

    public void setWrongResolved(String questionId, boolean resolved) {
        executors.diskIO().execute(() -> {
            examDao.setWrongResolved(questionId, resolved, System.currentTimeMillis());
            if (resolved && questionId != null) {
                // Marking a wrong question as resolved is exactly the work the "错题重练" task asks
                // for, so it moves the task and writes a WRONG_RETRY event. The idempotency key
                // stops a resolve → unresolved → resolve cycle from counting twice.
                studyPlanRepository.advanceTask(StudyTaskType.WRONG_QUESTIONS, 1, 0, questionId,
                        "wrong:" + questionId);
            }
        });
    }

    public void setBookmarked(String questionId, boolean bookmarked) {
        executors.diskIO().execute(() -> examDao.setBookmarked(questionId, bookmarked, System.currentTimeMillis()));
    }

    /**
     * Exam <-> Vocabulary linkage: lookup a word from exam passage locally or via AI context,
     * and allow adding directly to the exam system's wordbook (enters FSRS queue).
     */
    public void lookupWordInPassage(String rawWord, String passage, LookupCallback callback) {
        String cleanWord = rawWord.replaceAll("[^a-zA-Z]", "").toLowerCase(Locale.ROOT);
        if (cleanWord.isEmpty()) return;

        executors.networkIO().execute(() -> {
            Long wordId = wordDao.findWordIdByText(cleanWord);
            String contextMeaning = null;
            StringBuilder info = new StringBuilder();
            if (wordId != null) {
                var detail = wordDao.getWordDetailSync(wordId);
                if (detail != null && detail.senses != null) {
                    for (var s : detail.senses) {
                        info.append(s.pos).append(" ").append(s.meaningZh).append("\n");
                    }
                }
            }

            try {
                WordFlowApiService api = RetrofitClient.createService(
                        database.userSettingDao(), WordFlowApiService.class
                );
                Response<ApiResponse<AiDtos.ContextResponse>> resp = api.analyzeContext(
                        new AiDtos.ContextRequest(passage, Collections.singletonList(cleanWord))
                ).execute();
                if (resp.isSuccessful() && resp.body() != null && resp.body().data != null
                        && resp.body().data.analyses != null && !resp.body().data.analyses.isEmpty()) {
                    AiDtos.ContextAnalysisItem item = resp.body().data.analyses.get(0);
                    if (!Boolean.FALSE.equals(resp.body().data.isPreview)) {
                        info.append("\n【示例预览】配置 AI 模型后可获取原文语境解析。");
                    } else if (item != null && cleanWord.equalsIgnoreCase(item.word)
                            && item.contextMeaningZh != null && !item.contextMeaningZh.trim().isEmpty()) {
                        contextMeaning = item.contextMeaningZh;
                        info.append("\n【AI 原文语境解析】\n").append(item.contextMeaningZh);
                    }
                }
            } catch (Exception ignored) {
                if (info.length() == 0) {
                    info.append("本地词库暂未收录该词，连接后端可获取 AI 语境解析。");
                }
            }

            String finalBody = info.length() == 0 ? "暂无可用语境释义。" : info.toString().trim();
            String meaning = contextMeaning;
            executors.mainThread().execute(() -> callback.onResult(cleanWord, finalBody, meaning));
        });
    }

    public void addWordToWordbookFromExam(long wordId, String packId) {
        executors.diskIO().execute(() -> {
            String resolvedPack = (packId == null || packId.isEmpty()) ? "KAOYAN_1" : packId;
            UserWordProgressEntity existing = progressDao.getProgressSync(wordId, resolvedPack);
            long now = System.currentTimeMillis();
            if (existing != null) {
                existing.isInWordbook = true;
                existing.syncStatus = 1;
                existing.updatedAt = now;
                progressDao.upsert(existing);
            } else {
                progressDao.upsert(new UserWordProgressEntity(
                        UUID.randomUUID().toString(),
                        wordId,
                        resolvedPack,
                        true,
                        false,
                        0,
                        UserWordProgressEntity.STATE_NEW,
                        5.0,
                        0.0,
                        0,
                        0,
                        0L,
                        now,
                        1,
                        now
                ));
            }
        });
    }
}
