package com.myapp.myapplication.data.repository;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;

import com.myapp.myapplication.core.checkin.StreakCalculator;
import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.data.local.dao.AchievementDao;
import com.myapp.myapplication.data.local.dao.CheckInDao;
import com.myapp.myapplication.data.local.dao.LearningPlanDao;
import com.myapp.myapplication.data.local.dao.StudyStatsDao;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.data.local.entity.AchievementEntity;
import com.myapp.myapplication.data.local.entity.CheckInRecordEntity;
import com.myapp.myapplication.data.local.entity.LearningPlanEntity;
import com.myapp.myapplication.data.local.entity.UserAchievementEntity;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Check-in business logic. Every number surfaced to the UI is derived either from the
 * check_in_record table or from real learning records (review_log / exam_attempt /
 * ai_practice_record / study_session); nothing is fabricated.
 */
public class CheckInRepository {

    public interface Callback<T> {
        void onResult(T value);
    }

    public static class Summary {
        public boolean checkedToday;
        public int streak;
        public int longest;
        public int monthCount;
        public int total;
        public int monthSeconds;
        public final Set<LocalDate> checkedDates = new HashSet<>();
    }

    public static class CheckInResult {
        public boolean success;
        public boolean already;
        public int streak;
        public int monthCount;
        public int total;
        public final List<String> newlyUnlocked = new ArrayList<>();
        public String quoteEn = "";
        public String quoteZh = "";
    }

    public static class MonthData {
        public YearMonth month;
        public final Set<String> checkInKeys = new HashSet<>();
        public final Map<String, Integer> activity = new HashMap<>();
        public int checkInCount;
        public int monthSeconds;
        public int longest;
        public int currentStreak;
    }

    public static class DayDetail {
        public LocalDate date;
        public boolean checkedIn;
        public boolean future;
        public StudyStatsDao.DayStat stat;
        public int goalPercent;
    }

    public static class RecentSummary {
        public int activeDays;
        public int reviews;
        public int newWords;
        public int durationSec;
        public int exams;
        public int aiSessions;
    }

    public static class AchievementRow {        public String code;
        public String title;
        public String description;
        public String icon;
        public int target;
        public int progress;
        public boolean unlocked;
        public long unlockedAt;
    }

    private static final String[][] QUOTES = {
            {"Small steps every day build a language.", "每天一小步，语言自然成。"},
            {"Consistency beats intensity.", "持续胜过突击。"},
            {"A little progress each day adds up.", "每天一点进步，终会累积成河。"},
            {"You are what you repeatedly do.", "你由你反复做的事塑造。"},
            {"Keep showing up for yourself.", "为自己坚持出现。"},
            {"Words learned today become confidence tomorrow.", "今天记住的词，是明天的底气。"}
    };

    private final CheckInDao checkInDao;
    private final AchievementDao achievementDao;
    private final StudyStatsDao statsDao;
    private final LearningPlanDao planDao;
    private final AppExecutors executors;
    private MediatorLiveData<Summary> summaryLive;
    private MediatorLiveData<List<AchievementRow>> achievementsLive;

    public CheckInRepository(AppDatabase database, AppExecutors executors) {
        this.checkInDao = database.checkInDao();
        this.achievementDao = database.achievementDao();
        this.statsDao = database.studyStatsDao();
        this.planDao = database.learningPlanDao();
        this.executors = executors;
    }

    // ---------------------------------------------------------------- summary

    public LiveData<Summary> observeSummary() {
        if (summaryLive == null) {
            summaryLive = new MediatorLiveData<>();
            summaryLive.addSource(checkInDao.observeDates(), dates -> recomputeSummary());
            executors.diskIO().execute(() -> {
                ensureAchievementDefinitions();
                refreshAchievementsSync();
            });
        }
        return summaryLive;
    }

    public void refreshSummary(Callback<Summary> callback) {
        executors.diskIO().execute(() -> {
            Summary summary = computeSummarySync();
            executors.mainThread().execute(() -> {
                if (summaryLive != null) summaryLive.setValue(summary);
                if (callback != null) callback.onResult(summary);
            });
        });
    }

    private void recomputeSummary() {
        executors.diskIO().execute(() -> {
            Summary value = computeSummarySync();
            executors.mainThread().execute(() -> {
                if (summaryLive != null) summaryLive.setValue(value);
            });
        });
    }

    private Summary computeSummarySync() {
        List<String> keys = checkInDao.getDatesSync();
        Set<LocalDate> dates = new HashSet<>();
        for (String key : keys) dates.add(DayKeys.parse(key));
        LocalDate today = DayKeys.today();
        Summary summary = new Summary();
        summary.total = keys.size();
        summary.streak = StreakCalculator.currentStreak(dates, today);
        summary.longest = StreakCalculator.longestStreak(dates);
        summary.checkedToday = dates.contains(today);
        int monthCount = 0;
        YearMonth month = YearMonth.from(today);
        for (LocalDate date : dates) {
            if (YearMonth.from(date).equals(month)) monthCount++;
        }
        summary.monthCount = monthCount;
        summary.monthSeconds = statsDao.getDayStat(DayKeys.startOfMonth(today),
                DayKeys.endOfMonthExclusive(today)).durationSec;
        summary.checkedDates.addAll(dates);
        return summary;
    }

    // ---------------------------------------------------------------- check-in

    public void checkIn(Callback<CheckInResult> callback) {
        executors.diskIO().execute(() -> {
            LocalDate today = DayKeys.today();
            String key = DayKeys.key(today);
            CheckInResult result = new CheckInResult();
            try {
                boolean already = checkInDao.exists(key);
                if (!already) {
                    long now = System.currentTimeMillis();
                    long rowId = checkInDao.insert(new CheckInRecordEntity(
                            key, now, DayKeys.zone().getId(), now));
                    already = rowId == -1L;
                    result.success = !already;
                }
                result.already = already;
                ensureAchievementDefinitions();
                result.newlyUnlocked.addAll(refreshAchievementsSync());

                Summary summary = computeSummarySync();
                result.streak = summary.streak;
                result.monthCount = summary.monthCount;
                result.total = summary.total;
                int quoteIndex = Math.max(0, summary.streak - 1) % QUOTES.length;
                result.quoteEn = QUOTES[quoteIndex][0];
                result.quoteZh = QUOTES[quoteIndex][1];

                executors.mainThread().execute(() -> {
                    if (summaryLive != null) summaryLive.setValue(summary);
                    refreshAchievements();
                    if (callback != null) callback.onResult(result);
                });
            } catch (android.database.SQLException failure) {
                executors.mainThread().execute(() -> {
                    if (callback != null) callback.onResult(new CheckInResult());
                });
            }
        });
    }

    // ---------------------------------------------------------------- calendar

    public void loadMonth(YearMonth month, Callback<MonthData> callback) {
        executors.diskIO().execute(() -> {
            MonthData data = new MonthData();
            data.month = month;
            LocalDate first = month.atDay(1);
            LocalDate last = month.atEndOfMonth();
            for (String key : checkInDao.getDatesSync()) {
                LocalDate date = DayKeys.parse(key);
                if (YearMonth.from(date).equals(month)) {
                    data.checkInKeys.add(key);
                }
            }
            for (StudyStatsDao.DayActivity activity : statsDao.getActivityBetween(
                    DayKeys.startOfMonth(first), DayKeys.endOfMonthExclusive(first))) {
                data.activity.put(activity.date, activity.count);
            }
            data.checkInCount = checkInDao.countBetweenSync(DayKeys.key(first), DayKeys.key(last));
            data.monthSeconds = statsDao.getDayStat(DayKeys.startOfMonth(first),
                    DayKeys.endOfMonthExclusive(first)).durationSec;
            List<String> all = checkInDao.getDatesSync();
            Set<LocalDate> dates = new HashSet<>();
            for (String key : all) dates.add(DayKeys.parse(key));
            data.longest = StreakCalculator.longestStreak(dates);
            data.currentStreak = StreakCalculator.currentStreak(dates, DayKeys.today());
            executors.mainThread().execute(() -> callback.onResult(data));
        });
    }

    public void loadDayDetail(LocalDate date, Callback<DayDetail> callback) {
        executors.diskIO().execute(() -> {
            DayDetail detail = new DayDetail();
            detail.date = date;
            detail.checkedIn = checkInDao.exists(DayKeys.key(date));
            detail.future = date.isAfter(DayKeys.today());
            detail.stat = statsDao.getDayStat(DayKeys.startOfDay(date),
                    DayKeys.endOfDayExclusive(date));
            LearningPlanEntity plan = planDao.getPlanSync();
            int target = plan == null ? 0 : plan.dailyNewLimit + plan.dailyReviewLimit;
            if (target > 0) {
                int completed = Math.min(plan.dailyNewLimit, detail.stat.newWords)
                        + Math.min(plan.dailyReviewLimit, detail.stat.reviews);
                detail.goalPercent = Math.round(completed * 100f / target);
            }
            executors.mainThread().execute(() -> callback.onResult(detail));
        });
    }

    public void loadRecentDays(int days, Callback<RecentSummary> callback) {
        executors.diskIO().execute(() -> {
            LocalDate today = DayKeys.today();
            LocalDate from = today.minusDays(days - 1L);
            RecentSummary summary = new RecentSummary();
            StudyStatsDao.DayStat stat = statsDao.getDayStat(DayKeys.startOfDay(from),
                    DayKeys.endOfDayExclusive(today));
            summary.reviews = stat.reviews;
            summary.newWords = stat.newWords;
            summary.durationSec = stat.durationSec;
            summary.exams = stat.exams;
            summary.aiSessions = stat.aiSessions;
            for (StudyStatsDao.DayActivity activity : statsDao.getActivityBetween(
                    DayKeys.startOfDay(from), DayKeys.endOfDayExclusive(today))) {
                if (activity.count > 0) summary.activeDays++;
            }
            executors.mainThread().execute(() -> callback.onResult(summary));
        });
    }

    // ---------------------------------------------------------------- achievements

    public LiveData<List<AchievementRow>> observeAchievements() {
        if (achievementsLive == null) {
            achievementsLive = new MediatorLiveData<>();
            final List<AchievementEntity>[] defs = new List[]{new ArrayList<>()};
            final List<UserAchievementEntity>[] states = new List[]{new ArrayList<>()};
            achievementsLive.addSource(achievementDao.observeDefinitions(), list -> {
                if (list != null) defs[0] = list;
                achievementsLive.setValue(joinAchievements(defs[0], states[0]));
            });
            achievementsLive.addSource(achievementDao.observeUserStates(), list -> {
                if (list != null) states[0] = list;
                achievementsLive.setValue(joinAchievements(defs[0], states[0]));
            });
            executors.diskIO().execute(() -> {
                ensureAchievementDefinitions();
                refreshAchievementsSync();
            });
        }
        return achievementsLive;
    }

    private List<AchievementRow> joinAchievements(List<AchievementEntity> defs,
                                                  List<UserAchievementEntity> states) {
        Map<String, UserAchievementEntity> byCode = new LinkedHashMap<>();
        for (UserAchievementEntity state : states) byCode.put(state.achievementCode, state);
        List<AchievementRow> rows = new ArrayList<>();
        for (AchievementEntity def : defs) {
            AchievementRow row = new AchievementRow();
            row.code = def.code;
            row.title = def.title;
            row.description = def.description;
            row.icon = def.icon;
            row.target = def.targetValue;
            UserAchievementEntity state = byCode.get(def.code);
            if (state != null) {
                row.progress = state.progress;
                row.unlocked = state.unlocked;
                row.unlockedAt = state.unlockedAt;
            }
            rows.add(row);
        }
        return rows;
    }

    public void refreshAchievements() {
        executors.diskIO().execute(this::refreshAchievementsSync);
    }

    /** @return titles unlocked by this refresh (used to celebrate right after check-in). */
    private List<String> refreshAchievementsSync() {
        List<String> newlyUnlocked = new ArrayList<>();
        List<AchievementEntity> defs = achievementDao.getDefinitionsSync();
        if (defs.isEmpty()) return newlyUnlocked;

        List<String> keys = checkInDao.getDatesSync();
        Set<LocalDate> dates = new HashSet<>();
        for (String key : keys) dates.add(DayKeys.parse(key));
        int longest = StreakCalculator.longestStreak(dates);
        int mastered = statsDao.countMasteredSync();
        int exams = statsDao.countSubmittedExamsSync();
        int ai = statsDao.countAiSessionsSync();
        long now = System.currentTimeMillis();

        for (AchievementEntity def : defs) {
            int progress = switch (def.achievementType) {
                case AchievementEntity.TYPE_STREAK -> longest;
                case AchievementEntity.TYPE_WORDS -> mastered;
                case AchievementEntity.TYPE_EXAM -> exams;
                case AchievementEntity.TYPE_AI -> ai;
                default -> 0;
            };
            progress = Math.min(progress, def.targetValue);
            boolean unlocked = progress >= def.targetValue;
            UserAchievementEntity existing = achievementDao.getUserStateSync(def.code);
            if (existing != null && existing.unlocked) {
                // 已解锁的成就永不被回退，进度只增不减。
                unlocked = true;
            }
            long unlockedAt = existing != null && existing.unlocked ? existing.unlockedAt : 0;
            boolean isNew = unlocked && (existing == null || !existing.unlocked);
            if (isNew) {
                unlockedAt = now;
                newlyUnlocked.add(def.title);
            }
            boolean changed = existing == null
                    || existing.progress != progress
                    || existing.unlocked != unlocked
                    || existing.unlockedAt != unlockedAt;
            if (changed) {
                int updated = achievementDao.updateUserState(def.code, unlocked, unlockedAt, progress);
                if (updated == 0) {
                    achievementDao.insertUserState(new UserAchievementEntity(
                            def.code, unlocked, unlockedAt, progress));
                }
            }
        }
        return newlyUnlocked;
    }

    private void ensureAchievementDefinitions() {
        if (!achievementDao.getDefinitionsSync().isEmpty()) return;
        achievementDao.insertDefinitions(defaultAchievements());
    }

    public static List<AchievementEntity> defaultAchievements() {
        List<AchievementEntity> list = new ArrayList<>();
        list.add(new AchievementEntity("FIRST_CHECKIN", "初次打卡", "完成人生第一次学习签到",
                "streak", 1, AchievementEntity.TYPE_STREAK, 10));
        list.add(new AchievementEntity("STREAK_3", "三日不辍", "连续签到 3 天",
                "streak", 3, AchievementEntity.TYPE_STREAK, 20));
        list.add(new AchievementEntity("STREAK_7", "七日成习", "连续签到 7 天",
                "streak", 7, AchievementEntity.TYPE_STREAK, 30));
        list.add(new AchievementEntity("STREAK_15", "半月坚持", "连续签到 15 天",
                "streak", 15, AchievementEntity.TYPE_STREAK, 40));
        list.add(new AchievementEntity("STREAK_30", "一月不怠", "连续签到 30 天",
                "streak", 30, AchievementEntity.TYPE_STREAK, 50));
        list.add(new AchievementEntity("STREAK_100", "百日之约", "连续签到 100 天",
                "streak", 100, AchievementEntity.TYPE_STREAK, 60));
        list.add(new AchievementEntity("MASTER_100", "词汇破百", "累计掌握 100 个单词",
                "words", 100, AchievementEntity.TYPE_WORDS, 70));
        list.add(new AchievementEntity("MASTER_500", "词汇五百", "累计掌握 500 个单词",
                "words", 500, AchievementEntity.TYPE_WORDS, 80));
        list.add(new AchievementEntity("MASTER_1000", "词汇千计", "累计掌握 1000 个单词",
                "words", 1000, AchievementEntity.TYPE_WORDS, 90));
        list.add(new AchievementEntity("EXAM_1", "首战告捷", "完成第一套真题",
                "exam", 1, AchievementEntity.TYPE_EXAM, 100));
        list.add(new AchievementEntity("EXAM_10", "十卷磨砺", "完成 10 套真题",
                "exam", 10, AchievementEntity.TYPE_EXAM, 110));
        list.add(new AchievementEntity("EXAM_50", "五十卷成", "完成 50 套真题",
                "exam", 50, AchievementEntity.TYPE_EXAM, 120));
        list.add(new AchievementEntity("AI_50", "AI 共学", "完成 50 次 AI 学习",
                "ai", 50, AchievementEntity.TYPE_AI, 130));
        return list;
    }

    public static String formatDuration(int seconds) {
        if (seconds <= 0) return "0 分钟";
        int hours = seconds / 3600;
        int minutes = Math.round((seconds % 3600) / 60f);
        if (hours > 0) return hours + " 小时 " + minutes + " 分";
        return Math.max(1, minutes) + " 分钟";
    }
}
