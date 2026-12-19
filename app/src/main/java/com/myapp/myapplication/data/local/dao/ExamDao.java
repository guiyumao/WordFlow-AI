package com.myapp.myapplication.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.myapp.myapplication.data.local.entity.ExamAttemptEntity;
import com.myapp.myapplication.data.local.entity.ExamPaperEntity;
import com.myapp.myapplication.data.local.entity.WrongQuestionEntity;

import java.util.List;

@Dao
public interface ExamDao {

    @Query("SELECT COUNT(*) FROM exam_paper")
    int countPapersSync();

    @Query("SELECT EXISTS(SELECT 1 FROM exam_paper WHERE id = :paperId)")
    boolean paperExists(String paperId);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertPaper(ExamPaperEntity paper);

    @Query("SELECT * FROM exam_paper WHERE (:systemId = '' OR system_id = :systemId) ORDER BY year DESC, created_at DESC")
    LiveData<List<ExamPaperEntity>> observePapers(String systemId);

    @Query("SELECT * FROM exam_paper WHERE id = :paperId LIMIT 1")
    ExamPaperEntity getPaperSync(String paperId);

    @Query("SELECT * FROM exam_paper WHERE id = :paperId LIMIT 1")
    LiveData<ExamPaperEntity> observePaper(String paperId);

    @Query("SELECT * FROM exam_paper WHERE (:systemId = '' OR system_id = :systemId)")
    List<ExamPaperEntity> getPapersSync(String systemId);

    @Query("UPDATE exam_paper SET is_completed = 1 WHERE id = :paperId")
    void markPaperCompleted(String paperId);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertAttempt(ExamAttemptEntity attempt);

    @Query("UPDATE exam_attempt SET answers_json = :answers, elapsed_sec = :elapsedSec, " +
            "remaining_sec = :remainingSec, question_index = :questionIndex, section_times_json = :sectionTimes, sync_status = 1 " +
            "WHERE id = :id AND status = 'IN_PROGRESS'")
    void saveAttemptProgress(String id, String answers, int elapsedSec, int remainingSec, int questionIndex,
                             String sectionTimes);

    @Query("SELECT * FROM exam_attempt WHERE status = 'IN_PROGRESS' ORDER BY started_at DESC LIMIT 1")
    ExamAttemptEntity getLatestInProgressAttemptSync();

    @Query("SELECT * FROM exam_attempt WHERE id = :attemptId LIMIT 1")
    ExamAttemptEntity getAttemptSync(String attemptId);

    @Query("SELECT COUNT(*) FROM exam_attempt WHERE status = 'SUBMITTED'")
    LiveData<Integer> observeCompletedAttemptCount();

    @Query("SELECT * FROM exam_attempt WHERE status = 'SUBMITTED' ORDER BY submitted_at DESC LIMIT 20")
    LiveData<List<ExamAttemptEntity>> observeRecentSubmittedAttempts();

    @Query("SELECT * FROM exam_attempt WHERE paper_id = :paperId " +
            "ORDER BY max(submitted_at, started_at) DESC, id DESC LIMIT 30")
    LiveData<List<ExamAttemptEntity>> observePaperAttempts(String paperId);

    @Query("SELECT * FROM exam_attempt WHERE status = 'SUBMITTED' AND sync_status = 1 ORDER BY submitted_at, id LIMIT :limit")
    List<ExamAttemptEntity> getDirtySubmissions(int limit);

    @Query("UPDATE exam_attempt SET sync_status = 0 WHERE id = :id AND submitted_at = :submittedAt")
    void markSubmissionSynced(String id, long submittedAt);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertWrongQuestion(WrongQuestionEntity wq);

    @Query("SELECT * FROM wrong_question WHERE question_id = :questionId LIMIT 1")
    WrongQuestionEntity getWrongQuestionSync(String questionId);

    @Query("SELECT * FROM wrong_question WHERE (:systemId = '' OR system_id = :systemId) AND (:onlyUnresolved = 0 OR is_resolved = 0) ORDER BY wrong_count DESC, updated_at DESC")
    LiveData<List<WrongQuestionEntity>> observeWrongQuestions(String systemId, int onlyUnresolved);

    @Query("SELECT * FROM wrong_question WHERE is_resolved = 0 ORDER BY wrong_count DESC LIMIT 30")
    List<WrongQuestionEntity> getUnresolvedWrongQuestionsSync();

    @Query("SELECT COUNT(*) FROM wrong_question WHERE is_resolved = 0")
    LiveData<Integer> observeUnresolvedWrongCount();

    @Query("SELECT COUNT(*) FROM wrong_question WHERE is_resolved = 0")
    int countUnresolvedWrongSync();

    @Query("SELECT COUNT(*) FROM exam_attempt WHERE status = 'SUBMITTED'")
    int countSubmittedSync();

    @Query("UPDATE wrong_question SET is_resolved = :resolved, updated_at = max(updated_at + 1, :nowMs), sync_status = 1 WHERE question_id = :questionId")
    void setWrongResolved(String questionId, boolean resolved, long nowMs);

    @Query("UPDATE wrong_question SET is_bookmarked = :bookmarked, updated_at = max(updated_at + 1, :nowMs), sync_status = 1 WHERE question_id = :questionId")
    void setBookmarked(String questionId, boolean bookmarked, long nowMs);

    @Query("UPDATE wrong_question SET ai_diagnosis = :diagnosis, updated_at = max(updated_at + 1, :nowMs), sync_status = 1 WHERE question_id = :questionId")
    void updateAiDiagnosis(String questionId, String diagnosis, long nowMs);

    @Query("SELECT * FROM wrong_question WHERE sync_status = 1 ORDER BY updated_at, question_id LIMIT :limit")
    List<WrongQuestionEntity> getDirtyWrongQuestions(int limit);

    @Query("UPDATE wrong_question SET sync_status = 0 WHERE question_id = :id AND updated_at = :updatedAt")
    void markWrongQuestionSynced(String id, long updatedAt);
}
