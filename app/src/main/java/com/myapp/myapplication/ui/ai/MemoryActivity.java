package com.myapp.myapplication.ui.ai;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.LinearLayout;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.gson.Gson;
import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.ai.MemoryLesson;
import com.myapp.myapplication.core.ai.OfflineWordPractice;
import com.myapp.myapplication.core.ai.ScenePhotoCatalog;
import com.myapp.myapplication.core.ai.BundledSceneLibrary;
import com.myapp.myapplication.core.concurrency.Resource;
import com.myapp.myapplication.core.session.AccountSession;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.repository.AIRepository;
import com.myapp.myapplication.data.repository.SceneImageRepository;
import com.myapp.myapplication.data.repository.SceneImageWarmup;
import com.myapp.myapplication.data.repository.SceneMotionStore;
import com.myapp.myapplication.databinding.ActivityMemoryBinding;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Read the collocation, retrieve it with context, then transfer it to another situation. */
public class MemoryActivity extends AppCompatActivity {
    private ActivityMemoryBinding b;
    private MemoryLesson[] library;
    private MemoryLesson card;
    private AIRepository repo;
    private TtsHelper tts;
    private final Gson gson = new Gson();
    private int stage, score, independentMask;
    private boolean helped, checked, kept, pending;
    private String target, pack;

    public static Intent open(Context context,String target,String pack) {
        return new Intent(context,MemoryActivity.class).putExtra("target",target).putExtra("pack",pack);
    }

    /**
     * Opens exactly the card the learner tapped: the published scene is passed as JSON (with its
     * sceneId/version) instead of being looked up by phrase, so two released scenes that share a
     * phrase can never open each other's content.
     */
    public static Intent openLesson(Context context, String lessonJson, String pack) {
        return new Intent(context, MemoryActivity.class).putExtra("target", "")
                .putExtra("pack", pack).putExtra("lesson_json", lessonJson);
    }

    public static Intent openHistory(Context context, String pack) {
        return open(context, "", pack).putExtra("show_scene_history", true);
    }

    public static Intent openLibrary(Context context, String pack) {
        return open(context, "", pack).putExtra("show_scene_library", true);
    }

    @Override protected void onCreate(Bundle state) {
        ThemeManager.apply(this);
        super.onCreate(state);
        b = ActivityMemoryBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());
        ViewCompat.setOnApplyWindowInsetsListener(b.getRoot(),(v,insets) -> {
            var bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        repo = ((WordFlowApp)getApplication()).getAiRepository();
        sceneImages = ((WordFlowApp)getApplication()).getSceneImageRepository();
        warmup = ((WordFlowApp)getApplication()).getSceneImageWarmup();
        tts = new TtsHelper(this);
        pack = getIntent().getStringExtra("pack");
        target = MemoryLesson.normalize(getIntent().getStringExtra("target"));
        // Keep independent scene exercises separate from default meanings and learning order.
        // Released online scenes go first: when the editorial console publishes a phrase that also
        // exists in the bundled set, the card shown in the academy must open the published text.
        library = BundledSceneLibrary.merge(com.myapp.myapplication.core.ai.PublishedSceneStore.snapshot(),
                com.myapp.myapplication.core.learn.LearnContent.library(this),
                readScenes(R.raw.scene_photo_lessons), readScenes(R.raw.scene_cloud_lessons));
        b.back.setOnClickListener(v -> finish());
        b.history.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("场景练习记录")
                .setItems(new String[]{"本地记录", "云端记录（Web 与安卓）"}, (dialog, choice) -> {
                    if (choice == 0) showLocalHistory(); else showCloudHistory();
                }).setNegativeButton("关闭", null).show());
        if (state == null && getIntent().getBooleanExtra("show_scene_history", false)) {
            b.history.post(() -> {
                if (!isFinishing() && !isDestroyed()) b.history.performClick();
            });
        }
        repo.retryScenePractice(getApplicationContext());
        b.library.setOnClickListener(v -> choose());
        if (state == null && getIntent().getBooleanExtra("show_scene_library", false)) {
            b.library.post(() -> {
                if (!isFinishing() && !isDestroyed()) b.library.performClick();
            });
        }
        b.custom.setOnClickListener(v -> customize());
        b.audio.setOnClickListener(v -> narrate(false));
        b.slowAudio.setOnClickListener(v -> narrate(true));
        b.illustration.setOnClickListener(v -> narrate(false));
        b.next.setOnClickListener(v -> advance());
        b.motionToggle.setOnClickListener(v -> toggleMotion());
        b.shuffle.setOnClickListener(v -> shuffleArt());
        b.warm.setOnClickListener(v -> toggleWarmup());
        b.illustration.setCornerRadiusDp(10);
        loadMotionPreference();
        warmup.addListener(warmListener);
        warmup.refreshCounts();
        b.answer.setOnEditorActionListener((v,action,event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            if (!checked && stage > 0 && stage < 3) advance();
            return true;
        });
        b.hint.setOnClickListener(v -> {
            helped = true;
            feedback(card.hint(stage));
        });
        b.reveal.setOnClickListener(v -> {
            helped = true;
            checked = true;
            render();
            feedback("读一遍完整句子，再尝试独立回忆。");
        });
        b.retry.setOnClickListener(v -> start(card));
        b.keep.setOnClickListener(v -> {
            b.keep.setEnabled(false);
            var current = card;
            repo.keepPhrase(current,pack,id -> {
                if (isDestroyed() || isFinishing() || current != card) return;
                kept = id != null;
                b.keep.setEnabled(!kept);
                if (kept) b.keep.setText("已收录到 " + id + " · 按独立进度复习");
                else message("保存失败，请重试");
            });
        });
        if (state != null && state.containsKey("card")) {
            card = gson.fromJson(state.getString("card"),MemoryLesson.class);
            target = card.target;
            stage = state.getInt("stage");
            score = state.getInt("score");
            independentMask = state.getInt("independentMask");
            checked = state.getBoolean("checked");
            helped = state.getBoolean("helped");
            kept = state.getBoolean("kept");
            render();
            b.answer.setText(state.getString("typed"));
            feedback(state.getString("feedback",""));
            return;
        }
        if (target.isEmpty()) target = "come up with";
        String lessonJson = getIntent().getStringExtra("lesson_json");
        if (lessonJson != null && !lessonJson.isEmpty()) {
            try {
                MemoryLesson explicit = gson.fromJson(lessonJson, MemoryLesson.class);
                String explicitTarget = explicit == null ? "" : MemoryLesson.normalize(explicit.target);
                if (!explicitTarget.isEmpty() && explicit.validFor(explicitTarget)) {
                    explicit.target = explicitTarget;
                    target = explicitTarget;
                    start(explicit);
                    return;
                }
            } catch (RuntimeException ignored) {
                // A damaged extra falls back to the ordinary phrase lookup below.
            }
        }
        if (target.contains(" ")) {
            render();
            String requested = target;
            repo.readSavedPhrase(requested,saved -> {
                if (isDestroyed() || isFinishing() || card != null || pending) return;
                if (saved != null && saved.validFor(saved.target) && requested.equals(saved.phrase)) {
                    saved.target = requested;
                    start(saved);
                } else loadLocal();
            });
        } else loadLocal();
    }

    private void loadLocal() {
        // An exact phrase must win over other lessons sharing the same headword.
        for (var item : library) {
            if (item.phrase.equals(target) && startLocal(item)) return;
        }
        for (var item : library) {
            if (item.target.equals(target) && startLocal(item)) return;
        }
        render();
        status("正在读取离线词义…");
        String requested = target;
        var app = (WordFlowApp)getApplication();
        var db = app.getDatabase();
        app.getAppExecutors().diskIO().execute(() -> {
            MemoryLesson local = null;
            boolean failed = false;
            try {
                Long id = db.wordDao().findWordIdByText(requested);
                if (id == null) {
                    // Some imported headwords preserve case or punctuation.
                    String original = getIntent().getStringExtra("target");
                    if (original != null && !requested.equals(original)) id = db.wordDao().findWordIdByText(original);
                }
                if (id != null) {
                    var entry = db.wordDao().getWordDetailSync(id);
                    if (entry != null) {
                        var senses = new java.util.ArrayList<>(entry.senses);
                        senses.sort(java.util.Comparator.comparingInt(s -> s.senseOrder));
                        var definitions = new java.util.ArrayList<String>();
                        for (var sense : senses) {
                            if (sense.meaningZh == null || sense.meaningZh.trim().isEmpty()
                                    || sense.meaningZh.contains("待补充释义")) continue;
                            String pos = sense.pos == null || sense.pos.trim().isEmpty() ? "" : sense.pos + "  ";
                            definitions.add(pos + sense.meaningZh);
                        }
                        local = OfflineWordPractice.build(requested, definitions, entry.word.usPhonetic);
                    }
                }
            } catch (RuntimeException error) {
                failed = true;
                android.util.Log.w("MemoryActivity", "Unable to read local word", error);
            }
            MemoryLesson result = local;
            boolean readFailed = failed;
            app.getAppExecutors().mainThread().execute(() -> {
                if (isDestroyed() || isFinishing() || card != null || pending || !requested.equals(target)) return;
                if (result != null && result.validFor(requested)) start(result);
                else status(readFailed ? "读取离线词库失败，请返回后重试。"
                        : "「" + requested + "」在离线词库中没有可用释义。可用 AI 定制或选择本地练习。");
            });
        });
    }

    private boolean startLocal(MemoryLesson item) {
        var initial = gson.fromJson(gson.toJson(item), MemoryLesson.class);
        initial.target = target;
        if (!initial.validFor(target)) return false;
        start(initial);
        return true;
    }

    private MemoryLesson[] readScenes(int resource) {
        try (var reader = new InputStreamReader(getResources().openRawResource(resource),
                StandardCharsets.UTF_8)) {
            return gson.fromJson(reader, MemoryLesson[].class);
        } catch (java.io.IOException | RuntimeException error) {
            android.util.Log.w("MemoryActivity", "Unable to read bundled scenes: " + resource, error);
            return new MemoryLesson[0];
        }
    }

    private void choose() {
        var search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("搜索单词、搭配或中文释义");
        var matches = new ListView(this);
        var adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1);
        matches.setAdapter(adapter);
        var box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        box.setPadding(padding, 0, padding, 0);
        box.addView(search, new LinearLayout.LayoutParams(-1, -2));
        var empty = new android.widget.TextView(this);
        empty.setText("没有匹配的离线场景");
        empty.setVisibility(View.GONE);
        box.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        box.addView(matches, new LinearLayout.LayoutParams(-1,
                Math.round(Math.min(340f, getResources().getConfiguration().screenHeightDp * 0.48f)
                        * getResources().getDisplayMetrics().density)));
        matches.setEmptyView(empty);

        var visible = new java.util.ArrayList<MemoryLesson>();
        Runnable refresh = () -> {
            visible.clear();
            visible.addAll(BundledSceneLibrary.search(library, search.getText().toString()));
            var labels = new java.util.ArrayList<String>(visible.size());
            for (var lesson : visible) labels.add(lesson.phrase + "  ·  " + lesson.meaning);
            adapter.setNotifyOnChange(false);
            adapter.clear();
            adapter.addAll(labels);
            adapter.notifyDataSetChanged();
            matches.setSelection(0);
        };
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refresh.run(); }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        var dialog = new AlertDialog.Builder(this).setTitle("离线场景与固定搭配")
                .setView(box).setNegativeButton("关闭", null).create();
        matches.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= visible.size()) return;
            var selected = visible.get(position);
            dialog.dismiss();
            start(selected);
        });
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        refresh.run();
    }

    private void customize() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(22 * getResources().getDisplayMetrics().density);
        box.setPadding(pad,0,pad,0);
        EditText word = new EditText(this), scene = new EditText(this);
        word.setHint("英文单词或完整短语");
        word.setText(target);
        scene.setHint("情境，例如实习面试、机场改签");
        scene.setText("校园生活");
        for (EditText field : new EditText[]{word,scene}) {
            field.setSingleLine();
            box.addView(field);
        }
        var dialog = new AlertDialog.Builder(this).setTitle("定制两个记忆场景")
                .setMessage("输入一个词，练常用搭配。输入整条短语，练它在不同情境下的用法。生成时会将这两项发送给已配置的 AI 服务。")
                .setView(box).setNegativeButton("取消",null).setPositiveButton("生成练习",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String term = MemoryLesson.normalize(word.getText().toString());
            String setting = scene.getText().toString().trim();
            if (term.length()>80 || !term.matches("[a-z]+(?:[-' ][a-z]+)*")) {
                word.setError("请输入不超过 80 个字符的英文单词或短语"); return;
            }
            if (setting.isEmpty() || setting.length()>60) { scene.setError("请输入 1 到 60 个字符的场景"); return; }
            if (!AccountSession.isLoggedIn(this)) {
                new AlertDialog.Builder(this).setTitle("AI 定制需要登录")
                        .setMessage("登录已配置模型的服务器后可生成。也可以返回练习本地场景。")
                        .setPositiveButton("登录",(d,w) -> startActivity(new Intent(this,
                                com.myapp.myapplication.ui.account.LoginActivity.class)))
                        .setNegativeButton("返回",null).show();
                return;
            }
            dialog.dismiss();
            request(term,setting);
        });
    }

    private void request(String term,String scene) {
        if (pending) return;
        pending = true;
        b.custom.setEnabled(false);
        b.library.setEnabled(false);
        b.history.setEnabled(false);
        b.next.setEnabled(false);
        b.retry.setEnabled(false);
        b.keep.setEnabled(false);
        status("正在为 " + term + " 生成场景…");
        repo.memory(term,scene).observe(this,result -> {
            if (result.status == Resource.Status.LOADING) return;
            pending = false;
            b.custom.setEnabled(true);
            b.library.setEnabled(true);
            b.history.setEnabled(true);
            b.next.setEnabled(true);
            b.retry.setEnabled(true);
            b.keep.setEnabled(!kept);
            if (result.data != null && "ai".equals(result.data.source) && result.data.validFor(term)) {
                start(result.data);
            } else status(result.message == null ? "生成结果缺少可练习的短语，请重试。" : result.message);
        });
    }

    private void start(MemoryLesson lesson) {
        target = lesson.target;
        card = lesson;
        stage = score = independentMask = 0;
        kept = false;
        artVariant = 0;
        artWord = null;
        netArt = null;
        netKey = netPendingKey = null;
        currentFrame = -1;
        reset();
    }

    private void narrate(boolean slow) {
        if (card == null || (wordOnly() && stage == 1 && !checked)) return;
        String text = card.narration(stage, checked);
        if (!(slow ? tts.speakUsSlow(text) : tts.speakUs(text)))
            message("语音尚未就绪，请检查英语语音包");
    }

    private ScenePhotoCatalog photoCatalog;
    private boolean photoCatalogLoaded;
    private ScenePhotoCatalog.Photo lastPhoto;
    private Bitmap lastPhotoBitmap;

    private ScenePhotoCatalog.Photo offlinePhoto(boolean second) {
        if (!photoCatalogLoaded) {
            photoCatalogLoaded = true;
            try (var reader = new InputStreamReader(getAssets().open(ScenePhotoCatalog.MANIFEST),
                    StandardCharsets.UTF_8)) {
                photoCatalog = new ScenePhotoCatalog(reader);
            } catch (java.io.IOException | RuntimeException error) {
                android.util.Log.w("MemoryActivity", "Unable to load photo manifest", error);
            }
        }
        return photoCatalog == null ? null : photoCatalog.find(card, second);
    }

    private boolean showOfflinePhoto(boolean second) {
        var photo = offlinePhoto(second);
        if (photo == null) return false;
        if (!photo.equals(lastPhoto) || lastPhotoBitmap == null) {
            try (var stream = getAssets().open(ScenePhotoCatalog.DIRECTORY + photo.file())) {
                Bitmap bitmap = BitmapFactory.decodeStream(stream);
                if (bitmap == null) return false;
                lastPhoto = photo;
                lastPhotoBitmap = bitmap;
            } catch (java.io.IOException | RuntimeException error) {
                android.util.Log.w("MemoryActivity", "Unable to decode licensed photo", error);
                return false;
            }
        }
        currentFrame = -1;
        netKey = netPendingKey = null;
        netArt = null;
        b.illustration.setImage(lastPhotoBitmap, photo.file().hashCode(),
                com.myapp.myapplication.core.ai.LessonArt.motionHints(card, second));
        b.artBar.setVisibility(View.VISIBLE);
        b.credit.setText(photo.author() + " · " + photo.license() + " · 查看来源");
        b.credit.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("配图来源与授权")
                .setMessage(photo.title() + "\n" + photo.author() + " · " + photo.license()
                        + "\n" + photo.changes() + "\n\n" + photo.source() + "\n" + photo.licenseUrl())
                .setPositiveButton(android.R.string.ok, null).show());
        // The optional online variant command remains available on online photographs;
        // bundled photographs use exact, individually reviewed context matches.
        b.shuffle.setVisibility(View.GONE);
        return true;
    }

    private int currentFrame = -1;
    private boolean motionOn = true;
    private SceneImageRepository sceneImages;
    private SceneImageRepository.Art netArt;
    private String netKey, netPendingKey;
    private int artVariant;
    private boolean noMoreArt;
    private String artWord;
    private SceneImageWarmup warmup;
    private final SceneImageWarmup.Listener warmListener = (cached, total, running) -> {
        if (b == null) return;
        renderWarm(cached, total, running);
    };

    /** The whole book can be filled in ahead of time so a word never waits for the network. */
    private void toggleWarmup() {
        if (warmup == null) return;
        if (warmup.running()) {
            warmup.pause();
            message("已暂停配图下载，下次进入继续");
            return;
        }
        new AlertDialog.Builder(this).setTitle("为整个词表下载配图")
                .setMessage("会按词表顺序为每个词取一张图：先检索公开授权图片库，找不到再生成。"
                        + "只有当前已缓存 " + warmup.cached() + " 个词。建议在 Wi-Fi 下进行，可随时暂停，下次从这里继续。")
                .setNegativeButton("稍后", null)
                .setPositiveButton("开始", (d, w) -> {
                    warmup.start();
                    renderWarm(0, 0, true);
                }).show();
    }

    private void renderWarm(int cached, int total, boolean running) {
        if (total <= 0) {
            b.warm.setText(getString(R.string.memory_art_progress_plain, cached));
        } else {
            b.warm.setText(getString(running ? R.string.memory_art_progress_running
                    : R.string.memory_art_progress, cached, total));
        }
        b.warm.setTextColor(running ? ThemeManager.palette(this).accent
                : ThemeManager.palette(this).textSecondary);
    }

    /** Scene motion is generated per frame; the image itself stays a single static panel. */
    private void showArt(boolean second) {
        boolean animating = motionOn && ThemeManager.motionEnabled(this);
        b.illustration.setMotionEnabled(animating);
        // A word-only card is recalled from its Chinese meaning; the picture of that meaning
        // would simply hand over the answer, so it appears once the answer is checked.
        if (wordOnly() && (stage == 1 || stage == 2) && !checked) {
            currentFrame = -1;
            netPendingKey = null;
            netArt = null;
            b.illustration.clear();
            renderCredit(null);
            return;
        }
        if (showOfflinePhoto(second)) return;
        int frame = com.myapp.myapplication.core.ai.LessonArt.frame(card, second);
        if (frame >= 0) {
            if (frame == currentFrame) return;
            currentFrame = frame;
            netArt = null;
            netKey = netPendingKey = null;
            renderCredit(null);
            b.illustration.setFrame(frame, com.myapp.myapplication.core.ai.LessonArt.motionHints(card, second));
            return;
        }
        // No curated illustration for this word: ask the server for a searched photo, or a
        // generated one when no free picture fits. Worth it for thousands of words.
        currentFrame = -1;
        if (card == null) return;
        if (artWord == null || !artWord.equals(card.phrase)) {
            artWord = card.phrase;
            artVariant = 0;
            netArt = null;
            netKey = null;
            noMoreArt = false;
        }
        String key = card.phrase + "|" + artVariant;
        if (netArt != null && key.equals(netKey)) {
            b.illustration.setImage(netArt.bitmap, key.hashCode(),
                    com.myapp.myapplication.core.ai.LessonArt.motionHints(card, second));
            // The cached picture is already on screen: replace the "正在查找…" placeholder
            // with its credit, which is also where 换一张 becomes visible. Skipping this left
            // the loading line and hid the button for every already-downloaded word.
            renderCredit(null);
            return;
        }
        if (key.equals(netPendingKey)) return;
        netPendingKey = key;
        // Only blank the frame when there is nothing to show yet. When the learner taps
        // 换一张 the previous picture has to stay visible while the next variant loads,
        // otherwise a slow or offline request leaves an empty grey box.
        if (netArt == null) {
            b.illustration.clear();
            renderCredit("正在为该词查找配图…");
        }
        // sense 0 is the sense the card teaches; the prefetch job asks for the same id,
        // so the picture downloaded there is reused here instead of fetched again.
        sceneImages.load(card.phrase, 0, card.meaning, card.scene, card.first, artVariant, art -> {
            if (isDestroyed() || isFinishing()) return;
            if (!key.equals(netPendingKey)) return;
            netPendingKey = null;
            if (art == null) {
                // Nothing came back for this variant: keep whatever is already on screen and
                // say so in a toast, so the attribution line under the picture stays readable.
                if (netArt != null) message("没有找到新的配图，可稍后再试");
                else renderCredit("暂时没有可用的配图，可在联网后重试");
                return;
            }
            netArt = art;
            netKey = key;
            if (card == null || !key.startsWith(card.phrase + "|")) return;
            showArt(stage == 2);
        }, reason -> {
            if (isDestroyed() || isFinishing() || !key.equals(netPendingKey)) return;
            noMoreArt = true;
            netPendingKey = null;
            renderCredit(reason);
        });
    }

    /** One line under the picture: who made it, under which licence, or why it is missing. */
    private void renderCredit(String text) {
        b.credit.setOnClickListener(null);
        b.credit.setClickable(false);
        String line = text;
        if (line == null && netArt != null) {
            line = netArt.credit == null || netArt.credit.trim().isEmpty()
                    ? ("generate".equals(netArt.provider) ? "AI 生成配图" : "联网配图")
                    : netArt.credit;
            if (netArt.needsReview()) line = line + "｜语义待复核";
        }
        boolean show = line != null && !line.isEmpty();
        b.artBar.setVisibility(show ? View.VISIBLE : View.GONE);
        b.credit.setText(show ? line : "");
        b.shuffle.setVisibility(netArt != null && !noMoreArt ? View.VISIBLE : View.GONE);
    }

    private void shuffleArt() {
        if (card == null) return;
        if (noMoreArt) {
            renderCredit("没有更多合适的配图了");
            return;
        }
        artVariant++;
        // Keep netArt/netKey here on purpose: the old picture stays on screen until the next
        // variant actually decodes, so a failed fetch never blanks the card.
        netPendingKey = null;
        showArt(stage == 2);
    }

    private void loadMotionPreference() {
        var app = (WordFlowApp)getApplication();
        app.getAppExecutors().diskIO().execute(() -> {
            boolean enabled = SceneMotionStore.enabledSync(app.getDatabase());
            app.getAppExecutors().mainThread().execute(() -> {
                if (isDestroyed() || isFinishing()) return;
                motionOn = enabled;
                renderMotionToggle();
                currentFrame = -1;
                if (card != null) showArt(stage == 2);
            });
        });
    }

    private void toggleMotion() {
        motionOn = !motionOn;
        var app = (WordFlowApp)getApplication();
        boolean value = motionOn;
        app.getAppExecutors().diskIO().execute(() -> SceneMotionStore.set(app.getDatabase(), value));
        renderMotionToggle();
        currentFrame = -1;
        if (card != null) showArt(stage == 2);
        message(motionOn ? "动态场景已开启" : "已切换为静态图");
    }

    private void renderMotionToggle() {
        b.motionToggle.setText(motionOn ? "动态 开" : "动态 关");
        b.motionToggle.setTextColor(motionOn ? ThemeManager.palette(this).accent
                : ThemeManager.palette(this).textSecondary);
    }

    @Override protected void onPause() {
        tts.stop();
        if (b != null) b.illustration.setPaused(true);
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (b != null) b.illustration.setPaused(false);
        if (warmup != null) warmup.refreshCounts();
    }

    private void reset() {
        tts.stop();
        checked = helped = false;
        b.answer.setText("");
        b.answer.clearFocus();
        feedback("");
        status("");
        render();
        b.getRoot().post(() -> b.getRoot().scrollTo(0,0));
    }

    private void advance() {
        if (pending || card == null) return;
        if (stage == 3) { choose(); return; }
        if (stage > 0 && !checked) {
            String text = b.answer.getText().toString();
            if (text.trim().isEmpty()) { feedback("先试着写出答案，或者点首字母提示。"); return; }
            String error = card.feedback(text,stage);
            if (!error.isEmpty()) { helped = true; feedback(error); return; }
            checked = true;
            if (!helped) {
                score++;
                independentMask |= 1 << (stage - 1);
            }
            render();
            feedback(helped ? "答对了 · 本轮用过提示或重试" : "独立答对了！");
            return;
        }
        stage++;
        if (stage == 3) {
            // Dictionary recall/dictation is not a genuine scene. Keep it local.
            // A rotation from an older app build may have a total without per-stage outcomes.
            repo.saveMemoryPractice(card, score, getApplicationContext(),
                    !wordOnly() && score == Integer.bitCount(independentMask),
                    (independentMask & 1) != 0, (independentMask & 2) != 0);
        }
        reset();
    }

    private void showLocalHistory() {
        PracticeHistoryDialog.show(this, repo.observePracticeHistory("memory"), row -> {
            try {
                var lesson = gson.fromJson(row.result, MemoryLesson.class);
                if (lesson != null && lesson.validFor(lesson.target)) start(lesson);
                else message("这条记录无法读取");
            } catch (RuntimeException ex) {
                message("这条记录无法读取");
            }
        });
    }

    private void showCloudHistory() {
        ArrayAdapter<String> labels = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        labels.add("正在加载云端记录…");
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("云端场景记录")
                .setAdapter(labels, null).setPositiveButton("关闭", null).show();
        repo.cloudSceneHistory(getApplicationContext(), (result, error) -> {
            if (isDestroyed() || isFinishing() || !dialog.isShowing()) return;
            labels.clear();
            if (error != null) {
                labels.add(error);
                return;
            }
            if (result.items.isEmpty()) labels.add("暂无已同步的记录");
            var format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,
                    java.text.DateFormat.SHORT);
            for (var row : result.items) {
                String source = "web".equals(row.platform) ? "Web" : "android".equals(row.platform) ? "安卓" : "其他设备";
                labels.add(row.phrase + " · 独立答对 " + row.independentCount() + "/2\n"
                        + source + " · " + format.format(new java.util.Date(row.completedAt)));
            }
            if (result.total > result.items.size())
                labels.add("显示最近 " + result.items.size() + " 条，共 " + result.total + " 条");
            labels.add("刚完成的练习会在联网后同步，稍后可再查看。");
        });
    }

    private boolean wordOnly() {
        return card != null && OfflineWordPractice.SOURCE.equals(card.source);
    }

    private void render() {
        boolean show = card != null;
        boolean wordOnly = wordOnly();
        b.panel.setVisibility(show ? View.VISIBLE : View.GONE);
        b.next.setVisibility(show ? View.VISIBLE : View.GONE);
        b.keep.setVisibility(show && !wordOnly && (stage==0 || stage==3) ? View.VISIBLE : View.GONE);
        b.retry.setVisibility(stage==3 ? View.VISIBLE : View.GONE);
        if (!show) return;
        boolean quiz = stage==1 || stage==2;
        boolean hidden = quiz && !checked;
        boolean second = stage==2;
        b.options.setVisibility(quiz ? View.GONE : View.VISIBLE);
        b.history.setVisibility(quiz ? View.INVISIBLE : View.VISIBLE);
        b.phase.setText((wordOnly ? "离线词义练习" : ("ai".equals(card.source) ? "AI 生成" : (card.hasLicensedText() ? "授权语料"
                : (card.sceneId > 0 ? "线上场景 v" + card.version : "本地原创")))) +
                "     /     " + (wordOnly ? new String[]{"01   看义","02   回忆","03   听写","练习完成"}
                        : new String[]{"01   理解","02   回忆","03   迁移","练习完成"})[stage]);
        b.title.setText(stage==3 ? "独立答对  " + score + " / 2" :
                (wordOnly ? (second ? "听音写词" : (stage == 1 ? "看中文释义，回忆英文" : card.scene))
                        : (second ? "换个场景，写出完整短语" : (hidden ? "根据情境补全句子" : card.scene))));
        String line = second ? card.second : card.first;
        if (hidden) b.line.setText(MemoryLesson.mask(line,card.answer(stage)));
        else {
            var text = new SpannableString(line);
            var match = MemoryLesson.find(line,card.phrase);
            if (match.find()) {
                text.setSpan(new ForegroundColorSpan(ThemeManager.palette(this).accent),match.start(),match.end(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new StyleSpan(android.graphics.Typeface.BOLD),match.start(),match.end(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            b.line.setText(text);
        }
        b.translation.setText(second ? card.secondZh : card.firstZh);
        String textCredit = card.textAttribution(second);
        b.textCredit.setVisibility(textCredit.isEmpty() ? View.GONE : View.VISIBLE);
        b.textCredit.setOnClickListener(textCredit.isEmpty() ? null : v -> new AlertDialog.Builder(this)
                .setTitle("例句与译文来源").setMessage(textCredit)
                .setPositiveButton(android.R.string.ok, null).show());
        b.phrase.setVisibility(wordOnly ? View.GONE : View.VISIBLE);
        b.phrase.setText(hidden ? card.meaning : card.phrase + "  ·  " + card.meaning);
        b.tip.setText(card.tip);
        b.tip.setVisibility(hidden ? View.GONE : View.VISIBLE);
        showArt(second);
        b.audio.setVisibility(wordOnly && stage == 1 && hidden ? View.GONE : View.VISIBLE);
        b.slowAudio.setVisibility(b.audio.getVisibility());
        b.audio.setText(wordOnly ? "▷  听发音" : (hidden ? "▷  听挖空句" : "▷  听整句"));
        b.answer.setVisibility(hidden ? View.VISIBLE : View.GONE);
        b.tools.setVisibility(hidden ? View.VISIBLE : View.GONE);
        if (hidden) b.answer.setHint(card.answer(stage).contains(" ") ? "输入整条短语" : "输入缺少的单词");
        else {
            var keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(b.answer.getWindowToken(),0);
        }
        b.next.setText(hidden ? "核对答案" : (wordOnly ? new String[]{"遮住答案，开始回忆","再做一次听写","查看练习结果","选练习"}
                : new String[]{"遮住答案，开始回忆","换个场景再练","查看练习结果","练下一条短语"})[stage]);
        b.keep.setEnabled(!kept);
        b.keep.setText(kept ? "已加入单词本" : "＋ 将整条短语加入单词本");
    }

    private void status(String text) {
        b.status.setText(text);
        b.status.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void feedback(String text) {
        b.feedback.setText(text);
        b.feedback.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void message(String text) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (card == null) return;
        out.putString("card",gson.toJson(card));
        out.putInt("stage",stage);
        out.putInt("score",score);
        out.putInt("independentMask", independentMask);
        out.putBoolean("checked",checked);
        out.putBoolean("helped",helped);
        out.putBoolean("kept",kept);
        out.putString("typed",b.answer.getText().toString());
        out.putString("feedback",b.feedback.getText().toString());
    }

    @Override protected void onDestroy() {
        if (warmup != null) warmup.removeListener(warmListener);
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }
}
