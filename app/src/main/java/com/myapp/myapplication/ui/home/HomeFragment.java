package com.myapp.myapplication.ui.home;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.theme.ThemePalette;
import com.myapp.myapplication.core.time.DayKeys;
import com.myapp.myapplication.core.ui.ParticleBurstView;
import com.myapp.myapplication.data.repository.CheckInRepository;
import com.myapp.myapplication.data.local.entity.StudyTaskEntity;
import com.myapp.myapplication.databinding.FragmentHomeBinding;
import com.myapp.myapplication.databinding.ItemCheckinDayBinding;
import com.myapp.myapplication.ui.checkin.CheckInCalendarActivity;
import com.myapp.myapplication.ui.profile.StatisticsActivity;
import com.myapp.myapplication.ui.vocabulary.WordStudyActivity;
import com.myapp.myapplication.worker.CheckInReminder;

import java.time.LocalDate;
import java.util.List;

public class HomeFragment extends Fragment {

    private FragmentHomeBinding binding;
    private HomeViewModel viewModel;
    private CheckInRepository checkInRepository;
    private String activePackId = "KAOYAN_1";
    private int dailyNewLimit = 20;
    private int dailyReviewLimit = 100;
    private com.myapp.myapplication.core.plan.DailyGoal dailyGoal;
    private int remainingDue = -1, remainingNew = -1;
    private List<com.myapp.myapplication.data.local.pojo.WordListItem> practiceWords;
    private LocalDate displayedDate;
    private boolean deskOpen;
    private CheckInRepository.Summary lastSummary;
    private boolean checkInRunning = false;
    private ValueAnimator streakAnimator;
    private boolean viewDestroyed = false;

    private final Runnable refreshQueue = new Runnable() {
        @Override
        public void run() {
            if (binding == null) return;
            if (!DayKeys.today().equals(displayedDate)) {
                displayedDate=DayKeys.today();
                binding.focusCheck.setEnabled(false);
                updateGreeting();
                checkInRepository.refreshSummary(null);
                loadWeeklySummary();
            }
            if (boundPack != null) bindWord();
            refreshQuest();
            viewModel.refreshQueueClock();
            binding.getRoot().postDelayed(this, 30_000);
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        viewDestroyed = false;
        binding = FragmentHomeBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(HomeViewModel.class);
        checkInRepository = ((WordFlowApp) requireActivity().getApplication())
                .getCheckInRepository();

        initFocus();
        wireStudyLanding();
        updateGreeting();
        observeData();
        setupListeners();
        renderWeekStrip();
        loadWeeklySummary();
    }

    private android.content.SharedPreferences prefs;
    private com.myapp.myapplication.core.utils.TtsHelper tts;
    private androidx.lifecycle.LiveData<List<com.myapp.myapplication.data.local.pojo.WordListItem>> words;
    private androidx.lifecycle.LiveData<com.myapp.myapplication.data.local.pojo.WordDetailPojo> details;
    private String boundPack;

    private void initFocus() {
        prefs = requireContext().getSharedPreferences("home_" +
                com.myapp.myapplication.core.session.AccountScope.activeDatabaseName(requireContext()), 0);
        tts = new com.myapp.myapplication.core.utils.TtsHelper(requireContext());
        setFocus(prefs.getBoolean("focusLayout", false));
        selectScene(prefs.getInt("scene",0));
        boolean loggedIn = com.myapp.myapplication.core.session.AccountSession.isLoggedIn(requireContext());
        binding.avatar.setOnClickListener(v -> {
            if (com.myapp.myapplication.core.session.AccountSession.isLoggedIn(requireContext()))
                openTab(R.id.profileFragment);
            else startActivity(new Intent(requireContext(),com.myapp.myapplication.ui.account.LoginActivity.class));
        });
        binding.scene.setAlpha(theme().type.dark ? .96f : .48f);
        if (ThemeManager.motionEnabled(requireContext())) {
            binding.immersiveScroll.setAlpha(0f);
            binding.immersiveScroll.animate().alpha(1f).setDuration(220).start();
        }
        binding.syncHint.setText(loggedIn ? "同步中心  ›" : "仅本机  ›");
        binding.syncHint.setOnClickListener(v -> startActivity(new Intent(requireContext(),
                com.myapp.myapplication.ui.account.SyncCenterActivity.class)));
        binding.resumeStudy.setOnClickListener(v -> binding.btnStartLearn.performClick());
        binding.toFocus.setOnClickListener(v -> {
            deskOpen=false;
            prefs.edit().putBoolean("focusLayout",true).apply();
            setFocus(true);
        });

        binding.questGate.setOnClickListener(v->quest());
        binding.focusCheck.setOnClickListener(v -> binding.btnCheckin.performClick());
        binding.focusPack.setOnClickListener(v -> showEditPlanDialog());
        binding.progressText.setOnClickListener(v -> binding.btnHomeStatsMore.performClick());
        binding.learn.setOnClickListener(v -> {
            tap(v);
            if (remainingNew == 0) offerPractice("当前没有待学新词");
            else startActivity(WordStudyActivity.newIntent(requireContext(),activePackId,false)
                    .putExtra(WordStudyActivity.EXTRA_NEW_ONLY,true));
        });
        binding.review.setOnClickListener(v -> {
            tap(v);
            if (remainingDue == 0) offerPractice("今日复习已完成");
            else binding.btnStartReviewOnly.performClick();
        });
        binding.openLibrary.setOnClickListener(v -> openTab(R.id.vocabularyFragment));
        binding.openProgress.setOnClickListener(v -> binding.btnHomeStatsMore.performClick());
        binding.chooseScene.setOnClickListener(v -> options());
        binding.learn.setEnabled(false);
        binding.review.setEnabled(false);
        binding.focusCheck.setEnabled(false);
    }

    private void wireStudyLanding() {
        var study = binding.studyLanding;
        study.studyLearn.setOnClickListener(v -> openStudyAcademy(false));
        setupPullSearch();
        study.studyAssistant.setOnClickListener(v -> openTab(R.id.aiLearningFragment));
        study.studyReview.setOnClickListener(v -> binding.btnStartReviewOnly.performClick());
        study.studyCheckin.setOnClickListener(v -> binding.btnCheckin.performClick());
        study.studyWordcards.setOnClickListener(v -> binding.btnStartLearn.performClick());
        study.studyContent.setOnClickListener(v -> openTab(R.id.profileFragment));
        study.studyDashboard.setOnClickListener(v -> binding.btnHomeStatsMore.performClick());
        study.studyMore.setOnClickListener(v -> options());
        study.studySceneCard.setOnClickListener(v -> startActivity(
                com.myapp.myapplication.ui.ai.MemoryActivity.open(requireContext(), "", activePackId)));
        loadScenePhoto();
        binding.backToStudyLanding.setOnClickListener(v -> {
            deskOpen = false;
            prefs.edit().putBoolean("focusLayout", false).apply();
            setFocus(false);
        });
    }

    private long lastSearchOpenAt;

    /** 首页顶部下滑直接进入搜索页（参考不背单词：搜索不占常驻布局）。 */
    private void setupPullSearch() {
        var study = binding.studyLanding;
        float[] downY = {-1f};
        int threshold = ThemeManager.dp(requireContext(), 16);
        study.studyScroll.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downY[0] = event.getY();
                    break;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (downY[0] >= 0 && study.studyScroll.getScrollY() == 0
                            && event.getY() - downY[0] > threshold) {
                        long now = android.os.SystemClock.elapsedRealtime();
                        if (now - lastSearchOpenAt > 600) {
                            lastSearchOpenAt = now;
                            downY[0] = -1f;
                            openWordSearch();
                        }
                    }
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    downY[0] = -1f;
                    break;
            }
            return false;
        });
    }

    private void openWordSearch() {
        if (binding == null || getActivity() == null) return;
        startActivity(com.myapp.myapplication.ui.vocabulary.WordSearchActivity.open(requireContext()));
        getActivity().overridePendingTransition(R.anim.search_slide_down_in, R.anim.search_stay);
    }

    private void openStudyAcademy(boolean search) {
        startActivity(StudyAcademyActivity.open(requireContext(), activePackId, search));
    }

    private void loadScenePhoto() {
        var context = requireContext().getApplicationContext();
        var app = (WordFlowApp) requireActivity().getApplication();
        app.getAppExecutors().diskIO().execute(() -> {
            android.graphics.Bitmap bitmap = null;
            try (var input = context.getAssets().open("scene_photos/coffee_served.jpg")) {
                var options = new android.graphics.BitmapFactory.Options();
                options.inSampleSize = 2;
                bitmap = android.graphics.BitmapFactory.decodeStream(input, null, options);
            } catch (Exception ignored) {
                // 资源缺失时保留渐变占位底图
            }
            if (bitmap == null) return;
            var photo = bitmap;
            app.getAppExecutors().mainThread().execute(() -> {
                if (binding != null) binding.studyLanding.studySceneImage.setImageBitmap(photo);
            });
        });
    }

    private void openTab(int destination) {
        com.google.android.material.bottomnavigation.BottomNavigationView nav =
                requireActivity().findViewById(R.id.bottom_nav);
        nav.setSelectedItemId(destination);
    }

    private void quest(){
        startActivity(new Intent(requireContext(),com.myapp.myapplication.ui.vocabulary.QuestActivity.class));
    }
    private void refreshQuest(){
        var card=binding.questGate;
        var app=(WordFlowApp)requireActivity().getApplication();
        app.getAppExecutors().diskIO().execute(()->{
            var store=new com.myapp.myapplication.data.repository.QuestStore(app.getDatabase());
            app.getAppExecutors().mainThread().execute(()->{
                if(binding==null||binding.questGate!=card)return;
                binding.questLabel.setText("看图闯关   ★ "+store.quest.total()+" / 24   ›");
                binding.questReason.setText(store.reason());
            });
        });
    }

    private void story(){
        startActivity(new Intent(requireContext(),com.myapp.myapplication.ui.vocabulary.StoryActivity.class)
                .putExtra("pack",activePackId));
    }

    private void showStory(){
        int id=com.myapp.myapplication.core.learn.StoryBook.daily(DayKeys.today().toEpochDay());
        var item=com.myapp.myapplication.core.learn.StoryBook.ALL[id];
        var card=binding.storyCard;
        card.setOnClickListener(v->story());
        binding.storyTag.setText("每日精读   /   "+item.topic);
        binding.storyTitle.setText(item.title);
        binding.deskStoryTitle.setText(item.title);
        binding.storyScore.setText("4 个重点词   ·   开始阅读");
        com.myapp.myapplication.ui.vocabulary.LearnArt.showFrame(binding.storyImage,item.frame);
        var app=(WordFlowApp)requireActivity().getApplication();
        app.getAppExecutors().diskIO().execute(()->{
            var score=app.getDatabase().userSettingDao().getByKeySync("story.best."+id);
            if(score!=null)app.getAppExecutors().mainThread().execute(()->{
                if(binding!=null && binding.storyCard==card)
                    binding.storyScore.setText("最佳 "+score.value+" / 4   ·   继续精读");
            });
        });
    }

    private void options() {
        var menu=new com.myapp.myapplication.core.ui.WfBottomSheet(requireContext(),"外观与学习");
        menu.row("记忆曲线与真题词频",()->{menu.dismiss();startActivity(new Intent(requireContext(),
                com.myapp.myapplication.ui.vocabulary.InsightActivity.class).putExtra("pack",activePackId));});
        menu.row("看图闯关与今日推荐",()->{menu.dismiss();quest();});
        menu.row("英文影视片段学单词",()->{menu.dismiss();startActivity(
                new Intent(requireContext(),com.myapp.myapplication.ui.cinema.ClipCinemaActivity.class));});
        menu.row("每日图文精读",()->{menu.dismiss();story();});
        menu.row("AI 学习", () -> { menu.dismiss(); openTab(R.id.aiLearningFragment); });
        menu.row("真题练习", () -> { menu.dismiss(); openTab(R.id.examFragment); });
        menu.row("个人中心", () -> { menu.dismiss(); openTab(R.id.profileFragment); });
        menu.row("主题与动效",()->{menu.dismiss();startActivity(new Intent(requireContext(),
                com.myapp.myapplication.ui.settings.ThemeSettingsActivity.class));});
        menu.row("背景与照片",()->{menu.dismiss();showScenes();});
        menu.row("词书与每日计划",()->{menu.dismiss();showEditPlanDialog();});
        menu.row("每日单词与学习工作台",()->{menu.dismiss();deskOpen=true;setFocus(false);});
        menu.row("场景背词与短语",()->{menu.dismiss();startActivity(
                com.myapp.myapplication.ui.ai.MemoryActivity.open(requireContext(),"",activePackId));});
        menu.show();
    }

    private void tap(View v) {
        if(ThemeManager.preferences(requireContext()).haptics())
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        if(ThemeManager.motionEnabled(requireContext())){
            v.setScaleX(.97f);v.setScaleY(.97f);v.setAlpha(.86f);
            v.animate().scaleX(1).scaleY(1).alpha(1).setDuration(140).start();
        }
    }

    private final androidx.activity.result.ActivityResultLauncher<String[]> choosePhoto =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                    uri -> {
                        if (uri == null || binding == null) return;
                        try {
                            requireContext().getContentResolver().takePersistableUriPermission(uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            loadPhoto(uri);
                        } catch (SecurityException e) {
                            Toast.makeText(requireContext(),"无法长期读取这张图片，请选择本地图片",Toast.LENGTH_LONG).show();
                        }
                    });

    private int photoRequest;
    private void loadPhoto(android.net.Uri uri) {
        int request = ++photoRequest;
        var resolver = requireContext().getContentResolver();
        var root = binding.getRoot();
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            var options = new android.graphics.BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            try {
                try (var input = resolver.openInputStream(uri)) {
                    android.graphics.BitmapFactory.decodeStream(input,null,options);
                }
                if (options.outWidth <= 0 || options.outHeight <= 0) return null;
                options.inSampleSize = 1;
                while (Math.max(options.outWidth,options.outHeight) / options.inSampleSize > 1920)
                    options.inSampleSize *= 2;
                options.inJustDecodeBounds = false;
                try (var input = resolver.openInputStream(uri)) {
                    return android.graphics.BitmapFactory.decodeStream(input,null,options);
                }
            } catch (Exception unavailable) { return null; }
        }).thenAccept(bitmap -> root.post(() -> {
            if (binding == null || binding.getRoot() != root || request != photoRequest) return;
            if (bitmap == null) {
                if (uri.toString().equals(prefs.getString("photo",""))) prefs.edit().remove("photo").apply();
                Toast.makeText(requireContext(),"图片不可用，请重新选择",Toast.LENGTH_SHORT).show();
                return;
            }
            prefs.edit().putString("photo",uri.toString()).apply();
            binding.scene.setPhoto(bitmap);
            binding.immersiveScroll.refreshGlass();
        }));
    }

    private void showScenes() {
        var dialog = new BottomSheetDialog(requireContext());
        var scroll = new android.widget.ScrollView(requireContext());
        var panel = new LinearLayout(requireContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeManager.dp(requireContext(),20);
        panel.setPadding(pad,pad,pad,pad);
        scroll.addView(panel);
        dialog.setContentView(scroll);
        var title = new TextView(requireContext());
        title.setText("沉浸场景");
        title.setTextSize(21);
        title.setTextColor(theme().textPrimary);
        panel.addView(title);
        var strip = new android.widget.HorizontalScrollView(requireContext());
        var row = new LinearLayout(requireContext());
        strip.addView(row);
        panel.addView(strip);
        int selected = prefs.getInt("scene",0);
        for (int i=0; i<com.myapp.myapplication.core.ui.SceneView.NAMES.length; i++) {
            int index = i;
            var tile = new LinearLayout(requireContext());
            tile.setOrientation(LinearLayout.VERTICAL);
            var preview = new com.myapp.myapplication.core.ui.SceneView(requireContext(),null);
            preview.select(i);
            tile.addView(preview,pad*5,pad*6);
            var name = new TextView(requireContext());
            name.setText((selected == i && !prefs.contains("photo") ? "✓ " : "")
                    + com.myapp.myapplication.core.ui.SceneView.NAMES[i]);
            name.setGravity(android.view.Gravity.CENTER);
            name.setMinHeight(2*pad);
            tile.addView(name);
            tile.setPadding(0,pad/2,pad/2,0);
            tile.setOnClickListener(v -> {
                ++photoRequest;
                prefs.edit().remove("photo").apply();
                binding.scene.setPhoto(null);
                selectScene(index);
                dialog.dismiss();
            });
            row.addView(tile);
        }
        slider(panel,"亮度","brightness",50,100);
        slider(panel,"深色遮罩","mask",8,100);
        if (Build.VERSION.SDK_INT >= 31) slider(panel,"背景模糊","blur",0,16);
        var motion = new android.widget.CheckBox(requireContext());
        motion.setText("缓慢漂移（遵循全局动态背景与减少动效设置）");
        motion.setChecked(prefs.getBoolean("motion",true));
        motion.setOnCheckedChangeListener((v,on) -> {
            prefs.edit().putBoolean("motion",on).apply();
            updateMotion();
        });
        panel.addView(motion);
        var hidden = new android.widget.CheckBox(requireContext());
        hidden.setText("先隐藏中文释义，点击揭晓");
        hidden.setChecked(prefs.getBoolean("hideMeaning",false));
        hidden.setOnCheckedChangeListener((v,on) -> {
            prefs.edit().putBoolean("hideMeaning",on).apply();
            boundPack = null;
            bindWord();
        });
        panel.addView(hidden);
        var image = new android.widget.Button(requireContext());
        image.setText("从本机选择背景图片");
        image.setOnClickListener(v -> { dialog.dismiss(); choosePhoto.launch(new String[]{"image/*"}); });
        panel.addView(image);
        var themeButton = new android.widget.Button(requireContext());
        themeButton.setText("主题与动态背景设置");
        themeButton.setOnClickListener(v -> {
            dialog.dismiss();
            startActivity(new Intent(requireContext(),com.myapp.myapplication.ui.settings.ThemeSettingsActivity.class));
        });
        panel.addView(themeButton);
        dialog.show();
        dialog.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
    }

    private void slider(LinearLayout panel, String label, String key, int initial, int max) {
        var text = new TextView(requireContext());
        var bar = new android.widget.SeekBar(requireContext());
        bar.setMax(max);
        bar.setProgress(prefs.getInt(key,initial));
        text.setText(label + "   " + bar.getProgress());
        bar.setMinimumHeight(ThemeManager.dp(requireContext(),42));
        bar.setContentDescription(label);
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(android.widget.SeekBar v,int value,boolean user) {
                text.setText(label + "   " + value);
                prefs.edit().putInt(key,value).apply();
                adjustScene();
            }
            public void onStartTrackingTouch(android.widget.SeekBar v) {}
            public void onStopTrackingTouch(android.widget.SeekBar v) {}
        });
        panel.addView(text);
        panel.addView(bar);
    }

    private void adjustScene() {
        binding.scene.adjust(prefs.getInt("brightness",50),prefs.getInt("mask",8),prefs.getInt("blur",0));
    }

    private void updateMotion() {
        binding.scene.motion(isResumed() && binding.focusHome.getVisibility() == View.VISIBLE
                && prefs.getBoolean("motion",true) && ThemeManager.backgroundMotionEnabled(requireContext()));
    }

    private void offerPractice(String message) {
        var sheet = new com.myapp.myapplication.core.ui.WfBottomSheet(requireContext(),message);
        sheet.row("调整词书与每日目标", () -> { sheet.dismiss(); showEditPlanDialog(); });
        if (practiceWords != null && !practiceWords.isEmpty()) {
            var practice = new java.util.ArrayList<>(practiceWords);
            java.util.Collections.shuffle(practice);
            sheet.row("额外强化 · 不改变复习时间", () -> {
                sheet.dismiss();
                practiceCard(practice.subList(0,Math.min(5,practice.size())), 0, 0);
            });
        }
        sheet.show();
    }

    private void practiceCard(List<com.myapp.myapplication.data.local.pojo.WordListItem> cards,
                              int index, int correct) {
        if (index == cards.size()) {
            new AlertDialog.Builder(requireContext()).setTitle("本轮强化完成")
                    .setMessage("记得 " + correct + " / " + cards.size() + " 个词，未更改正式复习记录。")
                    .setPositiveButton("完成",null)
                    .setNeutralButton("再来一次",(d,w) -> practiceCard(cards,0,0)).show();
            return;
        }
        var card = cards.get(index);
        var dialog = new AlertDialog.Builder(requireContext())
                .setTitle("额外强化 · " + (index+1) + " / " + cards.size())
                .setMessage(card.word)
                .setPositiveButton("查看释义",null).setNegativeButton("结束",null).show();
        var reveal = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        reveal.setOnClickListener(v -> {
            dialog.setMessage(card.word + "\n\n" + card.primaryMeaningZh);
            reveal.setText("记得");
            reveal.setOnClickListener(next -> {
                dialog.dismiss();
                practiceCard(cards,index+1,correct+1);
            });
            var forgotten = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            forgotten.setText("忘了");
            forgotten.setOnClickListener(next -> {
                dialog.dismiss();
                practiceCard(cards,index+1,correct);
            });
        });
    }

    private void setFocus(boolean focus) {
        binding.focusHome.setVisibility(focus ? View.VISIBLE : View.GONE);
        binding.workbench.setVisibility(!focus && deskOpen ? View.VISIBLE : View.GONE);
        binding.studyLanding.getRoot().setVisibility(!focus && !deskOpen ? View.VISIBLE : View.GONE);

        updateMotion();
        if (requireActivity() instanceof com.myapp.myapplication.MainActivity host)
            host.immersiveHome(focus);
    }

    private void selectScene(int index) {
        index = Math.max(0, Math.min(index,com.myapp.myapplication.core.ui.SceneView.NAMES.length-1));
        binding.scene.select(index);
        adjustScene();
        binding.immersiveScroll.refreshGlass();
        prefs.edit().putInt("scene",index).apply();
    }

    private void bindWord() {
        String key = activePackId + DayKeys.today();
        if (key.equals(boundPack)) return;
        boundPack = key;
        var owner = getViewLifecycleOwner();
        if (words != null) words.removeObservers(owner);
        var repo = ((WordFlowApp) requireActivity().getApplication()).getVocabularyRepository();
        String pack = activePackId;
        String title = switch (pack) {
            case "KAOYAN_1" -> "考研英语一";
            case "KAOYAN_2" -> "考研英语二";
            case "CET4" -> "大学英语四级";
            case "CET6" -> "大学英语六级";
            case "DAILY" -> "日常英语";
            case "ACADEMIC" -> "学术英语";
            case "IELTS" -> "雅思英语 IELTS";
            case "SOFTWARE" -> "软件工程英语";
            default -> pack;
        };
        binding.focusPack.setText(title + "  ▾");
        words = repo.searchWords(pack,"","","",false,false,0,"daily");
        words.observe(owner, list -> {
            if (details != null) details.removeObservers(owner);
            binding.example.setText("");
            binding.example.setOnClickListener(null);
            practiceWords = list;
            boolean empty = list == null || list.isEmpty();
            for (View action : new View[]{binding.phonetic,binding.meaning,binding.favorite,binding.book,binding.memory})
                action.setVisibility(empty ? View.GONE : View.VISIBLE);
            if (empty) {
                binding.dailyWord.setText("选择词书");
                binding.dailyWord.setOnClickListener(v -> showEditPlanDialog());
                return;
            }
            var item = list.get(0);
            binding.memory.setOnClickListener(v -> startActivity(
                    com.myapp.myapplication.ui.ai.MemoryActivity.open(requireContext(),item.word,pack)));
            binding.dailyWord.setText(item.word);
            binding.dailyWord.setOnClickListener(v -> startActivity(
                    com.myapp.myapplication.ui.vocabulary.WordDetailActivity.newIntent(requireContext(),item.wordId,pack)));
            binding.phonetic.setText((item.usPhonetic == null ? "" : item.usPhonetic) + "   ·   发音");
            binding.phonetic.setOnClickListener(v -> {
                if (tts == null) tts = new com.myapp.myapplication.core.utils.TtsHelper(requireContext());
                if (!tts.speakUs(item.word)) Toast.makeText(requireContext(),
                        tts.isUnavailable() ? "请安装英语语音包" : "语音加载中，请再点一次",Toast.LENGTH_SHORT).show();
            });
            binding.meaning.setText(prefs.getBoolean("hideMeaning",false) ? "点击查看释义" : item.primaryMeaningZh);
            binding.meaning.setOnClickListener(v -> binding.meaning.setText(item.primaryMeaningZh));
            binding.favorite.setText(item.isFavorite ? "★  已收藏" : "☆  收藏");
            binding.favorite.setOnClickListener(v -> repo.toggleFavorite(item.wordId,pack));
            binding.book.setText(item.isInWordbook ? "✓  已入单词本" : "＋  加入单词本");
            binding.book.setOnClickListener(v -> repo.toggleWordbook(item.wordId,pack));
            details = repo.observeWordDetail(item.wordId);
            details.observe(owner, detail -> {
                if (detail != null && !detail.examples.isEmpty()) {
                    var example = detail.examples.get(0);
                    binding.example.setText(example.sentenceEn);
                    binding.example.setOnClickListener(v -> new AlertDialog.Builder(requireContext())
                            .setTitle("每日短句 · 词库例句")
                            .setMessage(example.sentenceEn + "\n\n" + example.sentenceZh)
                            .setNeutralButton("朗读", (d, which) -> {
                                if (tts == null || !tts.speakUs(example.sentenceEn))
                                    Toast.makeText(requireContext(),"英语语音暂不可用", Toast.LENGTH_SHORT).show();
                            }).setPositiveButton("关闭",null).show());
                }
            });
        });
    }

    private void updateGreeting() {
        LocalDate today = DayKeys.today();
        int hour = java.time.LocalTime.now().getHour();
        String greeting;
        if (hour < 6) {
            greeting = "夜深了，先休息一下";
        } else if (hour < 11) {
            greeting = "早上好，学习者";
        } else if (hour < 14) {
            greeting = "中午好，继续积累";
        } else if (hour < 19) {
            greeting = "下午好，保持节奏";
        } else {
            greeting = "晚上好，今日复盘";
        }
        binding.tvHomeGreeting.setText(greeting);
        String[] weekdays = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        binding.studyLanding.studyDate.setText(today.getMonthValue() + " 月 "
                + today.getDayOfMonth() + " 日 · " + weekdays[today.getDayOfWeek().getValue() - 1]);
        binding.tvHomeDate.setText(today.getMonthValue() + " 月 " + today.getDayOfMonth() + " 日 · "
                + weekdays[today.getDayOfWeek().getValue() - 1] + " · 每天进步一点点");
    }

    private void observeData() {
        viewModel.observePlan().observe(getViewLifecycleOwner(), plan -> {
            if (plan != null) {
                activePackId = plan.activePackId;
                dailyNewLimit = plan.dailyNewLimit;
                dailyReviewLimit = plan.dailyReviewLimit;
            }
            bindWord();

            binding.tvHomePackTitle.setText("今日学习计划 · " + activePackId);
            renderGoalProgress();
        });

        viewModel.observeQueueCounts().observe(getViewLifecycleOwner(), counts -> {
            if (counts == null) return;
            remainingDue = counts.remainingDue;
            remainingNew = counts.remainingNew;
            dailyGoal = com.myapp.myapplication.core.plan.DailyGoal.of(dailyNewLimit,
                    dailyReviewLimit, counts.newDone, counts.remainingNew,
                    counts.reviewDone, counts.remainingDue);
            binding.learnCount.setText(String.valueOf(remainingNew));
            binding.reviewCount.setText(String.valueOf(remainingDue));
            binding.learn.setEnabled(true);
            binding.review.setEnabled(true);
            binding.tvHomeNewCount.setText(String.valueOf(counts.remainingNew));
            binding.tvHomeDueCount.setText(String.valueOf(counts.remainingDue));
            binding.studyLanding.studyReviewCount.setText(remainingDue == 0 ? "今日到期词卡已完成"
                    : remainingDue + " 个到期词卡");
            binding.studyLanding.studyTodayCount.setText(
                    String.valueOf(Math.max(0, remainingNew) + Math.max(0, remainingDue)));
            binding.tvHomeTodayDone.setText("全部词书评分 " + counts.ratedToday + " 次 ›");
            renderGoalProgress();
        });

        viewModel.observeTodayTasks().observe(getViewLifecycleOwner(), tasks -> {
            if (tasks == null) return;
            int done = 0;
            int minutes = 0;
            for (StudyTaskEntity task : tasks) {
                if (StudyTaskEntity.STATUS_DONE.equals(task.status)) {
                    done++;
                } else {
                    minutes += task.estMinutes;
                }
            }
            binding.tvTaskSummary.setText(tasks.isEmpty()
                    ? "今日暂无任务，去词库选一个词包"
                    : "今日任务 " + done + "/" + tasks.size()
                    + " 已完成 · 剩余约 " + minutes + " 分钟");
        });

        viewModel.observeTodayPlan().observe(getViewLifecycleOwner(), plan -> {
            if (plan == null) return;
            if (plan.adjustReason == null || plan.adjustReason.trim().isEmpty()) {
                binding.tvTaskReason.setVisibility(View.GONE);
            } else {
                binding.tvTaskReason.setVisibility(View.VISIBLE);
                binding.tvTaskReason.setText("计划调整：" + plan.adjustReason);
            }
        });

        checkInRepository.observeSummary().observe(getViewLifecycleOwner(), summary -> {
            if (summary == null) return;
            lastSummary = summary;
            renderCheckIn(summary);
        });
    }

    private void renderCheckIn(CheckInRepository.Summary summary) {
        binding.tvCheckinMonth.setText("本月 " + summary.monthCount + " 天");
        binding.tvCheckinStreak.setText("连续学习 " + summary.streak + " 天");
        binding.checkLabel.setText(summary.checkedToday ? R.string.home_done : R.string.home_check);
        binding.checkDate.setText(DayKeys.today().format(java.time.format.DateTimeFormatter.ofPattern("MM/dd EEE'.'", java.util.Locale.US)));
        binding.checkSymbol.setImageResource(summary.checkedToday ? R.drawable.ic_check_circle : R.drawable.ic_focus_date);
        binding.focusCheck.setEnabled(!checkInRunning);
        binding.studyLanding.studyCheckin.setEnabled(!checkInRunning && !summary.checkedToday);
        binding.studyLanding.studyCheckin.setText(summary.checkedToday ? "已签到" : "立即签到");
        binding.studyLanding.studyCheckinMeta.setText("连续学习 " + summary.streak + " 天 · 本月 "
                + summary.monthCount + " 天");
        updateCheckInCardVisibility(summary.checkedToday);
        if (summary.checkedToday) {
            binding.tvCheckinTitle.setText(R.string.checkin_done);
            binding.btnCheckin.setText("已签到");
            binding.btnCheckin.setBackgroundResource(R.drawable.bg_checkin_done);
            binding.btnCheckin.setTextColor(theme().accent);
            binding.ivCheckinIcon.setImageResource(R.drawable.ic_check_circle);
            binding.flameBadge.setAlpha(1f);
        } else {
            binding.tvCheckinTitle.setText(R.string.checkin_today);
            binding.btnCheckin.setText("签到");
            binding.btnCheckin.setBackgroundResource(R.drawable.bg_checkin_action);
            binding.btnCheckin.setTextColor(theme().onPrimary);
            binding.ivCheckinIcon.setImageResource(R.drawable.ic_flame);
            binding.ivCheckinIcon.setImageTintList(
                    android.content.res.ColorStateList.valueOf(theme().accent));
            if (ThemeManager.motionEnabled(requireContext())) {
                startFlamePulse(binding.flameBadge);
            }
        }
        renderWeekStrip();
    }

    /** 今日未签到时常驻首页顶部醒目展示；签到完成后卡片淡出消失。 */
    private void updateCheckInCardVisibility(boolean checkedToday) {
        var card = binding.studyLanding.studyCheckinCard;
        if (checkedToday) {
            if (card.getVisibility() != View.VISIBLE) return;
            card.animate().cancel();
            if (!ThemeManager.motionEnabled(requireContext())) {
                card.setVisibility(View.GONE);
                return;
            }
            card.animate().alpha(0f).scaleX(0.98f).scaleY(0.98f).setDuration(180)
                    .withEndAction(() -> {
                        if (binding == null) return;
                        card.setVisibility(View.GONE);
                        card.setAlpha(1f);
                        card.setScaleX(1f);
                        card.setScaleY(1f);
                    }).start();
        } else {
            card.animate().cancel();
            card.setAlpha(1f);
            card.setScaleX(1f);
            card.setScaleY(1f);
            card.setVisibility(View.VISIBLE);
        }
    }

    /** Starts one pulse cycle; package-private so lifecycle tests can drive the real callback. */
    void startFlamePulse(View flameView) {
        flameView.animate().cancel();
        flameView.animate().scaleX(1.06f).scaleY(1.06f).setDuration(1400)
                .withEndAction(() -> {
                    if (viewDestroyed || binding == null || !flameView.isAttachedToWindow()) {
                        return;
                    }
                    flameView.animate().scaleX(1f).scaleY(1f).setDuration(1400).start();
                }).start();
    }

    private void renderWeekStrip() {
        if (binding == null) return;
        CheckInRepository.Summary summary = lastSummary;
        binding.layoutCheckinWeek.removeAllViews();
        ThemePalette palette = theme();
        LocalDate today = DayKeys.today();
        for (int i = 6; i >= 0; i--) {
            LocalDate date = today.minusDays(i);
            ItemCheckinDayBinding cell = ItemCheckinDayBinding.inflate(
                    getLayoutInflater(), binding.layoutCheckinWeek, false);
            cell.tvDayLabel.setText(DayKeys.weekdayShort(date));
            cell.tvDayNumber.setText(String.valueOf(date.getDayOfMonth()));
            boolean checked = summary != null && summary.checkedDates.contains(date);
            boolean isToday = date.equals(today);
            var drawable = new android.graphics.drawable.GradientDrawable();
            drawable.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            if (checked) {
                drawable.setColor(palette.accent);
                cell.tvDayNumber.setTextColor(palette.onPrimary);
                cell.tvDayLabel.setTextColor(palette.accent);
            } else if (isToday) {
                drawable.setColor(ThemeManager.withAlpha(palette.accent, 30));
                drawable.setStroke(ThemeManager.dp(requireContext(), 1.4f), palette.accent);
                cell.tvDayNumber.setTextColor(palette.accent);
                cell.tvDayLabel.setTextColor(palette.accent);
            } else {
                drawable.setColor(ThemeManager.withAlpha(palette.textHint, 26));
                cell.tvDayNumber.setTextColor(palette.textSecondary);
            }
            cell.dayCircle.setBackground(drawable);
            binding.layoutCheckinWeek.addView(cell.getRoot());
        }
    }

    private void renderGoalProgress() {
        if (binding == null) return;
        com.myapp.myapplication.core.plan.DailyGoal goal = dailyGoal;
        if (goal == null) {
            goal = com.myapp.myapplication.core.plan.DailyGoal.of(dailyNewLimit, dailyReviewLimit,
                    0, 0, 0, 0);
        }
        int target = goal.target();
        int done = goal.done();
        int percent = goal.percent();
        binding.goalRing.setPercent(percent);
        binding.progressText.setText("今日目标  " + done + " / " + target + "    ·    " + percent + "%  ›");
        binding.studyLanding.studyProgress.setProgress(percent);
        binding.studyLanding.studyGoalText.setText("新词 " + goal.newDone + " / " + goal.newTarget
                + (goal.reviewTarget > 0 ? " · 复习 " + goal.reviewDone + " / " + goal.reviewTarget : "")
                + " · 今日完成 " + percent + "%"
                + (!goal.empty() && percent >= 100 ? " · 已达成目标" : ""));
        binding.focusProgress.setProgress(percent);
        binding.pbCheckinGoal.setProgress(percent);
        String suffix;
        if (goal.empty()) {
            suffix = " · 今日暂无任务";
        } else if (percent >= 100) {
            suffix = " · 今日目标已达成";
        } else if (done > 0) {
            suffix = " · 继续保持";
        } else {
            suffix = " · 签到不等于完成任务";
        }
        binding.tvCheckinGoal.setText("今日目标 " + done + " / " + target + suffix
                + "\n新词 " + goal.newDone + " / " + goal.newTarget
                + " · 复习 " + goal.reviewDone + " / " + goal.reviewTarget);
    }

    private void loadWeeklySummary() {
        checkInRepository.loadRecentDays(7, summary -> {
            if (binding == null) return;
            if (summary.reviews == 0 && summary.newWords == 0 && summary.exams == 0
                    && summary.aiSessions == 0 && summary.durationSec == 0) {
                binding.tvHomeStatsBody.setText("近 7 天暂无学习记录，签到后开始今天的学习吧");
                return;
            }
            binding.tvHomeStatsBody.setText("学习 " + summary.activeDays + " 天 · 评分 "
                    + summary.reviews + " 次 · 新词 " + summary.newWords + " 个 · 时长 "
                    + CheckInRepository.formatDuration(summary.durationSec)
                    + (summary.exams > 0 ? " · 真题 " + summary.exams + " 套" : ""));
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        showStory();
        boolean fromWords = requireActivity() instanceof com.myapp.myapplication.MainActivity host && host.consumeDesk();
        deskOpen |= fromWords;
        setFocus(!deskOpen && prefs.getBoolean("focusLayout",false));
        selectScene(prefs.getInt("scene",0));
        if (prefs.contains("photo")) loadPhoto(android.net.Uri.parse(prefs.getString("photo","")));
        else binding.scene.setPhoto(null);
        refreshQueue.run();
        checkInRepository.refreshSummary(null);
        loadWeeklySummary();
    }

    @Override
    public void onPause() {
        if (binding != null) binding.getRoot().removeCallbacks(refreshQueue);
        if (binding != null) binding.scene.motion(false);
        super.onPause();
    }

    private void setupListeners() {
        binding.deskStoryOpen.setOnClickListener(v -> story());
        binding.deskQuest.setOnClickListener(v -> quest());
        binding.deskScene.setOnClickListener(v -> startActivity(
                com.myapp.myapplication.ui.ai.MemoryActivity.open(requireContext(), "", activePackId)));
        binding.deskDictation.setOnClickListener(v -> startActivity(new Intent(requireContext(),
                com.myapp.myapplication.ui.vocabulary.DictationActivity.class)
                .putExtra("pack", activePackId).putExtra("title", binding.tvHomePackTitle.getText().toString())));
        binding.btnStartLearn.setOnClickListener(v ->
                startActivity(WordStudyActivity.newIntent(requireContext(), activePackId, false))
        );

        binding.btnStartReviewOnly.setOnClickListener(v ->
                startActivity(WordStudyActivity.newIntent(requireContext(), activePackId, true))
        );

        binding.btnOpenTodayPlan.setOnClickListener(v ->
                startActivity(new android.content.Intent(requireContext(),
                        com.myapp.myapplication.ui.plan.TodayPlanActivity.class)));

        binding.btnOpenDiagnosis.setOnClickListener(v ->
                startActivity(new android.content.Intent(requireContext(),
                        com.myapp.myapplication.ui.diagnosis.DiagnosisActivity.class)));

        binding.btnEditPlan.setOnClickListener(v -> showEditPlanDialog());
        binding.tvHomeTodayDone.setOnClickListener(v -> showHistory());
        binding.btnHomeStatsMore.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), StatisticsActivity.class)));

        binding.cardHomeAi.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.aiLearningFragment)
        );

        binding.cardHomeExam.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.examFragment)
        );

        binding.btnCheckinCalendar.setOnClickListener(v -> openCalendar());
        binding.btnCheckin.setOnClickListener(v -> {
            if (lastSummary != null && lastSummary.checkedToday) {
                openCalendar();
            } else {
                performCheckIn();
            }
        });
        binding.cardCheckin.setOnClickListener(v -> {
            if (lastSummary != null && lastSummary.checkedToday) openCalendar();
            else performCheckIn();
        });
    }

    private void openCalendar() {
        startActivity(new Intent(requireContext(), CheckInCalendarActivity.class));
    }

    private void performCheckIn() {
        if (checkInRunning) return;
        checkInRunning = true;
        binding.btnCheckin.setEnabled(false);
        binding.focusCheck.setEnabled(false);
        binding.studyLanding.studyCheckin.setEnabled(false);
        checkInRepository.checkIn(result -> {
            checkInRunning = false;
            if (binding == null) return;
            binding.btnCheckin.setEnabled(true);
            binding.focusCheck.setEnabled(true);
            binding.studyLanding.studyCheckin.setEnabled(true);
            if (!result.success && !result.already) {
                Toast.makeText(requireContext(),"签到保存失败，请重试",Toast.LENGTH_SHORT).show();
                return;
            }
            if (result.already) {
                Toast.makeText(requireContext(), R.string.checkin_already, Toast.LENGTH_SHORT).show();
                checkInRepository.refreshSummary(null);
                return;
            }
            boolean focus=binding.focusHome.isShown();
            if (!focus) animateCheckIn(result.streak);
            else if (ThemeManager.motionEnabled(requireContext())) {
                View symbol=binding.checkSymbol;
                symbol.setScaleX(.65f);symbol.setScaleY(.65f);symbol.setAlpha(.25f);
                symbol.animate().scaleX(1).scaleY(1).alpha(1).setDuration(230).start();
            }
            vibrate();
            if (!focus) ParticleBurstView.burst(binding.flameBadge);
            loadWeeklySummary();
            CheckInReminder.dismissTodayNotification(requireContext());
            if (!focus) showSuccessSheet(result);
        });
    }

    private void animateCheckIn(int targetStreak) {
        binding.ivCheckinIcon.setImageResource(R.drawable.ic_check_circle);
        binding.ivCheckinIcon.setImageTintList(
                android.content.res.ColorStateList.valueOf(theme().accent));
        View flameView = binding.flameBadge;
        // The success spring shares the badge with the idle pulse; retire the pulse end action first.
        flameView.animate().cancel();
        flameView.setScaleX(0.6f);
        flameView.setScaleY(0.6f);
        flameView.animate().scaleX(1f).scaleY(1f)
                .setDuration(ThemeManager.motionEnabled(requireContext()) ? 420 : 0)
                .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f))
                .start();
        if (!ThemeManager.motionEnabled(requireContext())) {
            binding.tvCheckinStreak.setText("连续学习 " + targetStreak + " 天");
            return;
        }
        if (streakAnimator != null) streakAnimator.cancel();
        streakAnimator = ValueAnimator.ofInt(Math.max(0, targetStreak - 1), targetStreak);
        streakAnimator.setDuration(600);
        streakAnimator.addUpdateListener(animation -> {
            if (viewDestroyed || binding == null) return;
            binding.tvCheckinStreak.setText("连续学习 " + animation.getAnimatedValue() + " 天");
        });
        streakAnimator.start();
    }

    private void vibrate() {
        if (!ThemeManager.preferences(requireContext()).haptics()) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Vibrator vibrator = ContextCompat.getSystemService(requireContext(), Vibrator.class);
            if (vibrator != null && vibrator.hasVibrator()) {
                vibrator.vibrate(VibrationEffect.createOneShot(38,
                        VibrationEffect.DEFAULT_AMPLITUDE));
            }
        }
    }

    private void showSuccessSheet(CheckInRepository.CheckInResult result) {
        BottomSheetDialog dialog = new BottomSheetDialog(requireContext());
        View content = getLayoutInflater().inflate(R.layout.dialog_checkin_result, null, false);
        dialog.setContentView(content);
        TextView title = content.findViewById(R.id.tv_result_title);
        TextView streak = content.findViewById(R.id.tv_result_streak);
        TextView month = content.findViewById(R.id.tv_result_month);
        TextView achievements = content.findViewById(R.id.tv_result_achievements);
        TextView quoteEn = content.findViewById(R.id.tv_quote_en);
        TextView quoteZh = content.findViewById(R.id.tv_quote_zh);
        View start = content.findViewById(R.id.btn_start_study);

        title.setText(R.string.checkin_success_title);
        streak.setText("连续学习 " + result.streak + " 天");
        month.setText("本月累计 " + result.monthCount + " 天 · 总签到 " + result.total + " 天");
        quoteEn.setText(result.quoteEn);
        quoteZh.setText(result.quoteZh);
        if (!result.newlyUnlocked.isEmpty()) {
            achievements.setVisibility(View.VISIBLE);
            achievements.setText("解锁成就 · " + String.join("、", result.newlyUnlocked));
        }
        start.setOnClickListener(v -> {
            dialog.dismiss();
            startActivity(WordStudyActivity.newIntent(requireContext(), activePackId, false));
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setDimAmount(0.55f);
        }
        dialog.show();
    }

    private void showHistory() {
        ArrayAdapter<String> entries = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_list_item_1);
        AlertDialog history = new AlertDialog.Builder(requireContext())
                .setTitle("最近评分记录")
                .setAdapter(entries, null)
                .setPositiveButton("关闭", null)
                .create();
        var records = viewModel.observeReviewHistory();
        androidx.lifecycle.Observer<List<String>> observer = rows -> {
            entries.clear();
            if (rows == null || rows.isEmpty()) {
                entries.add("暂无复习记录");
            } else {
                entries.addAll(rows);
            }
        };
        history.setOnDismissListener(dialog -> records.removeObserver(observer));
        records.observe(getViewLifecycleOwner(), observer);
        history.show();
    }

    private void showEditPlanDialog() {
        boolean first = !prefs.getBoolean("guided",false);
        String[] packs = {"CET4", "CET6", "KAOYAN_1", "KAOYAN_2", "DAILY", "IELTS", "ACADEMIC", "SOFTWARE"};
        LinearLayout layout = new LinearLayout(requireContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(48, 24, 48, 12);

        Spinner spinner = new Spinner(requireContext());
        spinner.setAdapter(new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_dropdown_item, new String[]{"大学英语四级","大学英语六级","考研英语一","考研英语二","日常英语","雅思英语 IELTS","学术英语","软件工程英语"}));
        for (int i = 0; i < packs.length; i++) {
            if (packs[i].equals(activePackId)) {
                spinner.setSelection(i);
                break;
            }
        }
        layout.addView(spinner);
        TextView newLabel = new TextView(requireContext());
        newLabel.setText("每天学习新词（1–200 个）");
        layout.addView(newLabel);

        EditText etNew = new EditText(requireContext());
        etNew.setInputType(InputType.TYPE_CLASS_NUMBER);
        etNew.setHint("每日新词上限 (默认 20)");
        etNew.setText(String.valueOf(dailyNewLimit));
        layout.addView(etNew);

        TextView reviewLabel = new TextView(requireContext());
        reviewLabel.setText("每日复习上限（5–800 个）");
        layout.addView(reviewLabel);
        EditText etReview = new EditText(requireContext());
        etReview.setInputType(InputType.TYPE_CLASS_NUMBER);
        etReview.setHint("每日复习上限 (默认 100)");
        etReview.setText(String.valueOf(dailyReviewLimit));
        layout.addView(etReview);

        new AlertDialog.Builder(requireContext())
                .setTitle(first ? "选择词书，开始学习" : "调整每日学习计划")
                .setMessage("选择目标词书和每天的学习量。之后可从首页右上角调整。")
                .setView(layout)
                .setPositiveButton("保存", (dialog, which) -> {
                    String selectedPack = packs[spinner.getSelectedItemPosition()];
                    int newLim = parsePositiveInt(etNew.getText().toString(), 20);
                    int revLim = parsePositiveInt(etReview.getText().toString(), 100);
                    viewModel.savePlan(selectedPack, Math.min(200,newLim), Math.max(5,Math.min(800,revLim)), goal -> {
                        if (binding == null) return;
                        if (goal != null) prefs.edit().putBoolean("guided",true).apply();
                        Toast.makeText(requireContext(),goal == null ? "保存失败，请重试" :
                                "已更新计划 · 新词 " + goal.dailyNewTarget + " · 复习 " + goal.dailyReviewTarget,
                                Toast.LENGTH_SHORT).show();
                    });
                })
                .setNegativeButton(first ? "稍后设置" : "取消", (dialog,which) ->
                        prefs.edit().putBoolean("guided",true).apply())
                .show();
    }

    private int parsePositiveInt(String text, int fallback) {
        try {
            int val = Integer.parseInt(text.trim());
            return val > 0 ? val : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private ThemePalette theme() {
        return ThemeManager.palette(requireContext());
    }

    @Override
    public void onDestroyView() {
        if (getActivity() instanceof com.myapp.myapplication.MainActivity host)
            host.immersiveHome(false);
        if (tts != null) tts.shutdown();
        tts = null;
        practiceWords = null;
        words = null;
        details = null;
        boundPack = null;
        deskOpen = false;
        viewDestroyed = true;
        if (binding != null) {
            binding.getRoot().removeCallbacks(refreshQueue);
            // Covers both the idle pulse and the 420 ms success spring on the same badge.
            binding.flameBadge.animate().cancel();
        }
        if (streakAnimator != null) {
            streakAnimator.cancel();
            streakAnimator = null;
        }
        binding = null;
        super.onDestroyView();
    }
}
