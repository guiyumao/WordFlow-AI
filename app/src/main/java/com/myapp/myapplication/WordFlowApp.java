package com.myapp.myapplication;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

import com.myapp.myapplication.core.concurrency.AppExecutors;
import com.myapp.myapplication.data.local.db.AppDatabase;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.theme.ThemePreferences;
import com.myapp.myapplication.data.repository.AIRepository;
import com.myapp.myapplication.data.repository.CheckInRepository;
import com.myapp.myapplication.data.repository.ExamRepository;
import com.myapp.myapplication.data.repository.PublishedSceneRepository;
import com.myapp.myapplication.data.repository.ReviewRepository;
import com.myapp.myapplication.data.repository.SceneImageRepository;
import com.myapp.myapplication.data.repository.SceneImageWarmup;
import com.myapp.myapplication.data.repository.SettingsRepository;
import com.myapp.myapplication.data.repository.StudyPlanRepository;
import com.myapp.myapplication.data.repository.VocabularyRepository;

/**
 * Application entry point providing core singletons without heavy DI boilerplate.
 */
public class WordFlowApp extends Application {

    private AppExecutors appExecutors;
    private volatile AppDatabase database;
    private SettingsRepository settingsRepository;
    private VocabularyRepository vocabularyRepository;
    private ReviewRepository reviewRepository;
    private AIRepository aiRepository;
    private ExamRepository examRepository;
    private CheckInRepository checkInRepository;
    private StudyPlanRepository studyPlanRepository;
    private SceneImageRepository sceneImageRepository;
    private SceneImageWarmup sceneImageWarmup;
    private PublishedSceneRepository publishedSceneRepository;

    @Override
    public void onCreate() {
        super.onCreate();
        com.myapp.myapplication.core.network.RetrofitClient.AppContextHolder.install(this);
        appExecutors = new AppExecutors();
        database = AppDatabase.getInstance(this);
        // Server URL / client token are cached off the main thread so no UI ever queries Room.
        var settingsDao = database.userSettingDao();
        appExecutors.diskIO().execute(() ->
                com.myapp.myapplication.core.network.RetrofitClient.warm(settingsDao));
        settingsRepository = new SettingsRepository(database.userSettingDao(), appExecutors);
        vocabularyRepository = new VocabularyRepository(database, appExecutors);
        studyPlanRepository = new StudyPlanRepository(database, appExecutors);
        reviewRepository = new ReviewRepository(database, appExecutors, studyPlanRepository);
        aiRepository = new AIRepository(database, appExecutors, studyPlanRepository);
        examRepository = new ExamRepository(database, appExecutors);
        checkInRepository = new CheckInRepository(database, appExecutors);
        sceneImageRepository = new SceneImageRepository(this, database, appExecutors);
        sceneImageWarmup = new SceneImageWarmup(this, database, appExecutors, sceneImageRepository);
        publishedSceneRepository = new PublishedSceneRepository(this, database, appExecutors);
        publishedSceneRepository.warm();

        ThemeManager.install(this);
        ThemePreferences preferences = ThemeManager.preferences(this);
        if (preferences.needsLegacyThemeMigration()) {
            settingsRepository.loadLegacyTheme(mode -> {
                if (preferences.migrateLegacyTheme(mode)) ThemeManager.install(this);
            });
        }
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
            }

            @Override
            public void onActivityResumed(Activity activity) {
                ThemeManager.applyChrome(activity);
                ThemeManager.syncThemeIfNeeded(activity);
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivityStopped(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
            }
        });
        vocabularyRepository.ensureSeeded();
        var seedDb = database;
        ensureVocabulary(seedDb);
        examRepository.ensureSeeded();
        try {
            com.myapp.myapplication.worker.CheckInReminder.reschedule(this);
        } catch (IllegalStateException ignored) {
            // WorkManager not ready in some test environments; settings page re-arms it.
        }
    }

    private void ensureVocabulary(AppDatabase seedDb) {
        appExecutors.diskIO().execute(() -> {
            if(seedDb!=database)return;
            com.myapp.myapplication.data.local.db.LearnSeed.install(seedDb);
            try {
                com.myapp.myapplication.data.local.db.BundledLexicon.install(this,seedDb);
            } catch(RuntimeException error) {
                android.util.Log.e("WordFlow","Bundled vocabulary failed",error);
                if(seedDb==database) appExecutors.mainThread().execute(()->android.widget.Toast.makeText(
                        this,"离线词书导入失败，已保留原有数据。请检查可用空间后重启。",android.widget.Toast.LENGTH_LONG).show());
            }
        });
    }

    public AppExecutors getAppExecutors() {
        return appExecutors;
    }

    public AppDatabase getDatabase() {
        return database;
    }

    public SettingsRepository getSettingsRepository() {
        return settingsRepository;
    }

    public VocabularyRepository getVocabularyRepository() {
        return vocabularyRepository;
    }

    public ReviewRepository getReviewRepository() {
        return reviewRepository;
    }

    public AIRepository getAiRepository() {
        return aiRepository;
    }

    public ExamRepository getExamRepository() {
        return examRepository;
    }

    public CheckInRepository getCheckInRepository() {
        return checkInRepository;
    }

    public SceneImageRepository getSceneImageRepository() {
        return sceneImageRepository;
    }

    public SceneImageWarmup getSceneImageWarmup() {
        return sceneImageWarmup;
    }

    public StudyPlanRepository getStudyPlanRepository() {
        return studyPlanRepository;
    }

    public PublishedSceneRepository getPublishedSceneRepository() {
        return publishedSceneRepository;
    }

    /**
     * Rebuilds every repository against the Room file of the given account scope.
     * Used after login / logout / account switch; the UI is restarted by the caller so that
     * no fragment keeps a reference to the previous account's data.
     */
    public void rebuildForAccount(String userId) {
        database = AppDatabase.switchToAccount(this, userId, appExecutors.diskIO());
        var settingsDao = database.userSettingDao();
        appExecutors.diskIO().execute(() ->
                com.myapp.myapplication.core.network.RetrofitClient.warm(settingsDao));
        settingsRepository = new SettingsRepository(database.userSettingDao(), appExecutors);
        vocabularyRepository = new VocabularyRepository(database, appExecutors);
        studyPlanRepository = new StudyPlanRepository(database, appExecutors);
        reviewRepository = new ReviewRepository(database, appExecutors, studyPlanRepository);
        aiRepository = new AIRepository(database, appExecutors, studyPlanRepository);
        examRepository = new ExamRepository(database, appExecutors);
        checkInRepository = new CheckInRepository(database, appExecutors);
        sceneImageRepository = new SceneImageRepository(this, database, appExecutors);
        sceneImageWarmup = new SceneImageWarmup(this, database, appExecutors, sceneImageRepository);
        publishedSceneRepository = new PublishedSceneRepository(this, database, appExecutors);
        publishedSceneRepository.warm();
        vocabularyRepository.ensureSeeded();
        var seedDb = database;
        ensureVocabulary(seedDb);
        examRepository.ensureSeeded();
    }
}
