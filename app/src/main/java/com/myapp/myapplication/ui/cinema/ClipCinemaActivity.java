package com.myapp.myapplication.ui.cinema;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.*;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.clip.*;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.ui.WfBottomSheet;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.local.pojo.WordDetailPojo;
import com.myapp.myapplication.data.repository.ClipStore;
import com.myapp.myapplication.ui.vocabulary.MotionSceneView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 英文影视片段学单词.
 *
 * <p>One screen lists the packaged clips, the other plays a single extract with bilingual
 * subtitles, whole-clip or single-line looping and tap-a-word lookup. Everything runs from
 * local assets: no network, no模型, no user video.
 */
public final class ClipCinemaActivity extends AppCompatActivity {

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z][A-Za-z'’\\-]*");

    private WordFlowApp app;
    private ClipStore store;
    private ClipLibrary library;
    private TtsHelper voice;

    private Clip clip;
    private VideoView video;
    private LinearLayout body;
    private ScrollView scroll;
    private TextView enView, zhView, lineLabel, positionLabel, playButton, loopClipButton, loopLineButton;
    private TextView subtitleButton, coverHint;
    private LinearLayout wordStrip;
    private final Handler ticker = new Handler(Looper.getMainLooper());

    private int lineIndex = -1;
    private int linesSeen = 0;
    private boolean prepared, paused, loopClip = true, loopLine, showZh = true, finished;
    private long lastSavedAt;

    private int pad, ink, muted, accent, onPrimary;

    public static Intent open(Context context) {
        return new Intent(context, ClipCinemaActivity.class);
    }

    @Override protected void onCreate(Bundle state) {
        ThemeManager.apply(this);
        super.onCreate(state);
        WindowCompat.enableEdgeToEdge(getWindow());
        app = (WordFlowApp) getApplication();
        voice = new TtsHelper(this);
        pad = ThemeManager.dp(this, 16);
        ink = ThemeManager.color(this, R.attr.wfTextPrimary);
        muted = ThemeManager.color(this, R.attr.wfTextSecondary);
        accent = ThemeManager.color(this, R.attr.wfAccent);
        onPrimary = ThemeManager.color(this, R.attr.wfOnPrimary);
        setContentView(loading("正在读取片段库…"));
        loadLibrary();
    }

    // ---------------------------------------------------------------- library + list

    private void loadLibrary() {
        app.getAppExecutors().diskIO().execute(() -> {
            String error = null;
            ClipLibrary loaded = null;
            ClipStore created = new ClipStore(app.getDatabase(), app.getAiRepository());
            try {
                loaded = created.library(this);
            } catch (RuntimeException failure) {
                error = failure.getMessage();
            }
            ClipLibrary result = loaded;
            String message = error;
            ClipStore ready = created;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (result == null) {
                    setContentView(loading("片段库加载失败：" + message));
                    return;
                }
                store = ready;
                library = result;
                showList();
            });
        });
    }

    private View loading(String text) {
        var column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(ThemeManager.palette(this).bg);
        column.setGravity(Gravity.CENTER);
        var label = new TextView(this);
        label.setText(text);
        label.setTextColor(muted);
        label.setTextSize(15);
        column.addView(label);
        return column;
    }

    private void showList() {
        stopTicker();
        releaseVideo();
        var progress = store.progress;
        column();
        var header = row();
        var back = label(header, "‹  返回", 16, accent);
        back.setMinWidth(ThemeManager.dp(this, 64));
        back.setOnClickListener(v -> finish());
        var title = label(header, "英文影视片段", 21, ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        label(header, "生词 " + progress.keptTotal(), 13, accent);

        label(body, "原声台词 + 双语字幕，点任意单词即可查词收录。整段循环用来磨耳朵，单句循环用来跟读。",
                13, muted);

        for (Clip item : library.clips) {
            var card = row();
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setBackground(ThemeManager.glassCard(this, 16));
            card.setPadding(ThemeManager.dp(this, 10), ThemeManager.dp(this, 10),
                    ThemeManager.dp(this, 12), ThemeManager.dp(this, 10));
            var cover = new MotionSceneView(this);
            cover.setLightweight(true);
            cover.setCornerRadiusDp(10);
            cover.setMotionEnabled(ThemeManager.motionEnabled(this));
            cover.setFrame(item.coverFrame, item.title, item.scene);
            cover.setContentDescription("片段封面 · " + item.scene);
            card.addView(cover, ThemeManager.dp(this, 118), ThemeManager.dp(this, 74));
            var column = new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPadding(ThemeManager.dp(this, 12), 0, 0, 0);
            card.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
            label(column, item.title, 17, ink).setTypeface(Typeface.DEFAULT_BOLD);
            label(column, item.scene + "   ·   " + item.duration() + "   ·   " + item.words.size() + " 个生词",
                    12, muted);
            int percent = progress.percent(item);
            var entry = progress.peek(item.id);
            String status = entry == null ? "未开始"
                    : (entry.completed ? "已完成" : "看到第 " + entry.linesSeen + " / " + item.lines.size() + " 句");
            label(column, status + (percent > 0 && percent < 100 ? "   ·   " + percent + "%" : ""),
                    12, percent >= 100 ? ThemeManager.color(this, R.attr.wfSuccess) : accent);
            card.setOnClickListener(v -> open(item.id));
        }

        var about = new WfBottomSheet(this, "片段来源与授权");
        var source = label(body, "片段来源与授权", 14, accent);
        source.setOnClickListener(v -> {
            about.row(library.film.attribution(), null);
            about.row(library.film.source, null);
            about.row("片段经裁剪与压缩仅用于本应用内的语言学习，未做二次改编。", null);
            about.show();
        });
        if (library.film.note != null) label(body, library.film.note, 12, muted);
    }

    // ---------------------------------------------------------------- player

    private void open(String clipId) {
        Clip target = library.byId(clipId);
        if (target == null) return;
        clip = target;
        finished = false;
        lineIndex = -1;
        linesSeen = store.progress.peek(clip.id) == null ? 0 : store.progress.peek(clip.id).linesSeen;
        prepared = false;
        paused = true;
        showPlayer();
        prepare(target);
    }

    private void showPlayer() {
        column();
        var header = row();
        var back = label(header, "‹  片段", 16, accent);
        back.setOnClickListener(v -> {
            persist(true);
            showList();
        });
        var title = label(header, clip.title, 18, ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        subtitleButton = label(header, showZh ? "字幕 双语" : "字幕 英文", 13, accent);
        subtitleButton.setOnClickListener(v -> {
            showZh = !showZh;
            subtitleButton.setText(showZh ? "字幕 双语" : "字幕 英文");
            renderLine(lineIndex, false);
        });

        var holder = new FrameLayout(this);
        var aspect = new LinearLayout.LayoutParams(-1, Math.round((getResources().getDisplayMetrics()
                .widthPixels - pad * 2) * 266f / 640f));
        holder.setLayoutParams(aspect);
        var rounded = new GradientDrawable();
        rounded.setColor(0xFF000000);
        rounded.setCornerRadius(ThemeManager.dp(this, 14));
        holder.setBackground(rounded);
        video = new VideoView(this);
        holder.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        coverHint = new TextView(this);
        coverHint.setText("▶");
        coverHint.setTextSize(34);
        coverHint.setTextColor(0xCCFFFFFF);
        coverHint.setGravity(Gravity.CENTER);
        coverHint.setLayoutParams(new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        coverHint.setContentDescription("播放");
        coverHint.setOnClickListener(v -> togglePlay());
        holder.addView(coverHint);
        body.addView(holder);

        var meter = row();
        lineLabel = label(meter, "第 1 / " + clip.lines.size() + " 句", 13, accent);
        lineLabel.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        positionLabel = label(meter, "00:00 / " + clip.duration(), 12, muted);

        enView = label(body, "", 20, ink);
        enView.setTypeface(Typeface.SERIF);
        enView.setLineSpacing(ThemeManager.dp(this, 4), 1f);
        enView.setMovementMethod(LinkMovementMethod.getInstance());
        enView.setHighlightColor(0x00000000);
        zhView = label(body, "", 14, muted);

        var transport = row();
        button(transport, "◀ 上一句", false, () -> step(-1));
        playButton = button(transport, "▶ 播放", true, this::togglePlay);
        button(transport, "下一句 ▶", false, () -> step(1));

        var modes = row();
        loopClipButton = button(modes, "整段循环 · 开", false, () -> {
            loopClip = !loopClip;
            if (loopClip) loopLine = false;
            syncLoopButtons();
        });
        loopLineButton = button(modes, "单句循环 · 关", false, () -> {
            loopLine = !loopLine;
            if (loopLine) loopClip = false;
            if (loopLine) {
                ClipLine line = clip.line(lineIndex < 0 ? 0 : lineIndex);
                if (line != null) seek(line.startMs);
            }
            syncLoopButtons();
        });

        wordStrip = row();
        var footer = label(body, library.film.attribution(), 11, muted);
        footer.setOnClickListener(v -> Toast.makeText(this,
                (library.film.note == null ? library.film.source : library.film.note),
                Toast.LENGTH_LONG).show());

        renderLine(0, true);
        syncLoopButtons();
    }

    private void prepare(Clip target) {
        app.getAppExecutors().diskIO().execute(() -> {
            File file = null;
            String error = null;
            try {
                file = copyAsset(target.asset);
            } catch (Exception failure) {
                error = failure.getMessage();
            }
            File result = file;
            String message = error;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing() || clip != target || video == null) return;
                if (result == null) {
                    Toast.makeText(this, "片段准备失败：" + message, Toast.LENGTH_LONG).show();
                    return;
                }
                video.setVideoURI(Uri.fromFile(result));
                video.setOnPreparedListener(player -> {
                    prepared = true;
                    player.setLooping(false);
                    paused = true;
                    coverHint.setVisibility(View.VISIBLE);
                    Tick();
                });
                video.setOnCompletionListener(player -> onClipEnd());
                video.setOnErrorListener((player, what, extra) -> {
                    Toast.makeText(this, "片段播放失败（" + what + "）", Toast.LENGTH_LONG).show();
                    return true;
                });
            });
        });
    }

    private File copyAsset(String asset) throws Exception {
        File dir = new File(getCacheDir(), "clips");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("无法创建缓存目录");
        File target = new File(dir, asset.replace('/', '_'));
        var entry = getAssets().open(asset);
        try (InputStream input = entry; FileOutputStream output = new FileOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) > 0) output.write(buffer, 0, read);
        }
        return target;
    }

    private void Tick() {
        stopTicker();
        ticker.postDelayed(new Runnable() {
            @Override public void run() {
                if (prepared) tick();
                ticker.postDelayed(this, 100);
            }
        }, 100);
    }

    private void tick() {
        if (clip == null || video == null || !prepared) return;
        int position = video.getCurrentPosition();
        ClipLine current = clip.line(lineIndex);
        if (loopLine && !paused && current != null && position > current.endMs + 260) {
            video.seekTo(current.startMs);
            return;
        }
        if (loopClip && !paused && position >= clip.durationMs - 160) {
            video.seekTo(0);
            lineIndex = -1;
            return;
        }
        int index = clip.lineIndexAt(position);
        if (index != lineIndex) renderLine(index, false);
        if (!loopClip && !loopLine && !paused && position >= clip.durationMs - 200) {
            onClipEnd();
            return;
        }
        positionLabel.setText(String.format(Locale.ROOT, "%s / %s", clock(position), clip.duration()));
        store.progress.watch(clip.id, position, Math.max(linesSeen, lineIndex + 1));
        linesSeen = Math.max(linesSeen, lineIndex + 1);
        if (System.currentTimeMillis() - lastSavedAt > 2500) persist(false);
    }

    private static String clock(int ms) {
        return String.format(Locale.ROOT, "%02d:%02d", ms / 60000, ms / 1000 % 60);
    }

    private void renderLine(int index, boolean force) {
        if (clip == null) return;
        ClipLine line = clip.line(index);
        if (line == null) return;
        if (!force && index == lineIndex && enView.getText().length() > 0) {
            lineIndex = index;
            return;
        }
        lineIndex = index;
        enView.setText(styled(line, index));
        zhView.setText(showZh ? line.zh : "");
        zhView.setVisibility(showZh ? View.VISIBLE : View.GONE);
        lineLabel.setText(getString(R.string.clip_line_position, index + 1, clip.lines.size()));
        fillWordStrip(index);
    }

    /** Every word is tappable; the clip's own target words are bold and accented. */
    private CharSequence styled(ClipLine line, int index) {
        SpannableString text = new SpannableString(line.en);
        Matcher matcher = TOKEN.matcher(line.en);
        while (matcher.find()) {
            String token = matcher.group();
            ClipWord known = targetWord(index + 1, token);
            text.setSpan(new WordSpan(token, line, known != null ? accent : ink, known != null),
                    matcher.start(), matcher.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text;
    }

    private ClipWord targetWord(int lineNumber, String token) {
        for (ClipWord word : clip.words) {
            if (word.line == lineNumber && word.matches(token)) return word;
        }
        return null;
    }

    private final class WordSpan extends ClickableSpan {
        private final String token;
        private final ClipLine line;
        private final int color;
        private final boolean bold;

        WordSpan(String token, ClipLine line, int color, boolean bold) {
            this.token = token;
            this.line = line;
            this.color = color;
            this.bold = bold;
        }

        @Override public void onClick(View widget) {
            lookUp(token, line);
        }

        @Override public void updateDrawState(TextPaint draw) {
            draw.setColor(color);
            draw.setUnderlineText(false);
            if (bold) draw.setTypeface(Typeface.DEFAULT_BOLD);
        }
    }

    private void fillWordStrip(int index) {
        wordStrip.removeAllViews();
        List<ClipWord> words = clip.wordsInLine(index + 1);
        if (words.isEmpty()) {
            label(wordStrip, "本句没有标注生词 · 仍可点字幕查任何词", 12, muted);
            return;
        }
        for (ClipWord word : words) {
            boolean kept = store.progress.isKept(clip.id, word.w);
            var chip = label(wordStrip, (kept ? "✓ " : "＋ ") + word.w, 13, kept
                    ? ThemeManager.color(this, R.attr.wfSuccess) : accent);
            chip.setBackground(ThemeManager.pill(this, ThemeManager.withAlpha(accent, 34), accent));
            chip.setPadding(ThemeManager.dp(this, 10), ThemeManager.dp(this, 6),
                    ThemeManager.dp(this, 10), ThemeManager.dp(this, 6));
            var params = new LinearLayout.LayoutParams(-2, -2);
            params.setMargins(0, 0, ThemeManager.dp(this, 8), 0);
            chip.setLayoutParams(params);
            chip.setOnClickListener(v -> lookUp(word.surface(), clip.line(index)));
        }
    }

    private void lookUp(String token, ClipLine line) {
        String surface = ClipStore.clean(token);
        if (surface.isEmpty() || clip == null) return;
        ClipWord known = targetWord(clip.lines.indexOf(line) + 1, surface);
        app.getAppExecutors().diskIO().execute(() -> {
            WordDetailPojo detail = store.lookup(surface);
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                showWordPanel(surface, detail, known, line);
            });
        });
    }

    private void showWordPanel(String surface, WordDetailPojo detail, ClipWord known, ClipLine line) {
        var sheet = new WfBottomSheet(this, surface);
        StringBuilder meaning = new StringBuilder();
        if (known != null && known.zh != null) {
            meaning.append(known.pos == null ? "" : known.pos + "  ").append(known.zh);
        }
        if (detail != null && detail.senses != null) {
            for (int i = 0; i < Math.min(2, detail.senses.size()); i++) {
                var sense = detail.senses.get(i);
                if (sense.meaningZh == null || sense.meaningZh.trim().isEmpty()) continue;
                if (meaning.length() > 0) meaning.append("\n");
                meaning.append(sense.pos == null ? "" : sense.pos + "  ").append(sense.meaningZh);
            }
        }
        if (meaning.length() == 0) meaning.append("词典未收录这个词，可先按语境记忆。");
        if (detail != null && detail.word != null && detail.word.usPhonetic != null
                && !detail.word.usPhonetic.trim().isEmpty()) {
            var phonetic = new TextView(this);
            phonetic.setText(getString(R.string.clip_phonetic,
                    detail.word.usPhonetic.replaceAll("^/|/$", "")));
            phonetic.setTextSize(14);
            phonetic.setTextColor(muted);
            sheet.body.addView(phonetic);
        }
        var gloss = new TextView(this);
        gloss.setText(meaning);
        gloss.setTextSize(17);
        gloss.setTextColor(ink);
        gloss.setPadding(0, ThemeManager.dp(this, 8), 0, ThemeManager.dp(this, 8));
        sheet.body.addView(gloss);

        if (line != null) {
            sheet.row("本句：" + line.en, null);
            sheet.row(line.zh, null);
        }

        boolean kept = known != null && store.progress.isKept(clip.id, known.w);
        sheet.row(kept ? "✓ 已收录到单词本" : "＋ 收录到单词本", kept ? null : () -> {
            ClipWord target = known != null ? known : new ClipWord(surface, "—",
                    "影视片段取词", surface, 1);
            store.keepWord(clip.id, target, surface, ok -> runOnUiThread(() -> {
                Toast.makeText(this, ok ? "已加入单词本，按独立进度复习" : "收录失败，请重试",
                        Toast.LENGTH_SHORT).show();
                if (ok && lineIndex >= 0) fillWordStrip(lineIndex);
            }));
            sheet.dismiss();
        });
        sheet.row("▶ 朗读这个词", () -> {
            if (!voice.speakUs(surface)) Toast.makeText(this, "英语语音暂不可用", Toast.LENGTH_SHORT).show();
        });
        if (detail != null && detail.word != null) {
            sheet.row("查看完整词条 ›", () -> {
                startActivity(com.myapp.myapplication.ui.vocabulary.WordDetailActivity
                        .newIntent(this, detail.word.id, store.activePack()));
                sheet.dismiss();
            });
        }
        sheet.show();
    }

    // ---------------------------------------------------------------- transport

    private void togglePlay() {
        if (!prepared || video == null) return;
        if (video.isPlaying()) {
            video.pause();
            paused = true;
            playButton.setText("▶ 播放");
            coverHint.setVisibility(View.VISIBLE);
            persist(true);
        } else {
            if (finished) {
                finished = false;
                video.seekTo(0);
                lineIndex = -1;
            }
            video.start();
            paused = false;
            playButton.setText("❚❚ 暂停");
            coverHint.setVisibility(View.GONE);
            renderLine(clip.lineIndexAt(video.getCurrentPosition()), false);
        }
    }

    private void step(int delta) {
        if (clip == null) return;
        int next = Math.max(0, Math.min(clip.lines.size() - 1, lineIndex + delta));
        ClipLine line = clip.line(next);
        if (line == null) return;
        seek(line.startMs);
        renderLine(next, true);
        if (!paused && video != null) video.start();
    }

    private void seek(int ms) {
        if (video == null || !prepared) return;
        video.seekTo(Math.max(0, ms));
    }

    private void onClipEnd() {
        if (clip == null || finished) return;
        finished = true;
        paused = true;
        if (video != null) video.pause();
        if (playButton != null) playButton.setText("▶ 重播");
        if (coverHint != null) coverHint.setVisibility(View.VISIBLE);
        store.progress.complete(clip.id);
        store.progress.watch(clip.id, clip.durationMs, clip.lines.size());
        persist(true);
        if (isDestroyed() || isFinishing()) return;
        var sheet = new WfBottomSheet(this, "片段完成");
        int kept = store.progress.peek(clip.id) == null ? 0 : store.progress.peek(clip.id).kept.size();
        sheet.row("本片段 " + clip.lines.size() + " 句 · 已收录 " + kept + " / " + clip.words.size() + " 个生词", null);
        sheet.row("↻ 再看一遍", () -> {
            finished = false;
            seek(0);
            lineIndex = -1;
            togglePlay();
            sheet.dismiss();
        });
        Clip next = nextAfter(clip);
        if (next != null) sheet.row("下一个片段：" + next.title + " ›", () -> {
            sheet.dismiss();
            open(next.id);
        });
        sheet.row("返回片段列表", () -> {
            sheet.dismiss();
            showList();
        });
        sheet.show();
    }

    private Clip nextAfter(Clip current) {
        int index = library.indexOf(current.id);
        if (index < 0) return null;
        return library.clips.get((index + 1) % library.size());
    }

    private void syncLoopButtons() {
        if (loopClipButton != null) loopClipButton.setText(loopClip ? "整段循环 · 开" : "整段循环 · 关");
        if (loopLineButton != null) loopLineButton.setText(loopLine ? "单句循环 · 开" : "单句循环 · 关");
    }

    private void persist(boolean force) {
        if (store == null || clip == null) return;
        long now = System.currentTimeMillis();
        if (!force && now - lastSavedAt < 2000) return;
        lastSavedAt = now;
        ClipStore target = store;
        app.getAppExecutors().diskIO().execute(() -> {
            try {
                target.save();
            } catch (RuntimeException ignored) {
                // Progress is best effort; the next tick retries.
            }
        });
    }

    private void stopTicker() {
        ticker.removeCallbacksAndMessages(null);
    }

    private void releaseVideo() {
        if (video != null) {
            try {
                video.stopPlayback();
            } catch (RuntimeException ignored) {
                // A half-prepared player throws here; the surface is gone anyway.
            }
            video = null;
        }
        prepared = false;
    }

    @Override protected void onPause() {
        super.onPause();
        if (video != null && video.isPlaying()) {
            video.pause();
            paused = true;
            if (playButton != null) playButton.setText("▶ 播放");
        }
        stopTicker();
        if (voice != null) voice.stop();
        persist(true);
    }

    @Override protected void onResume() {
        super.onResume();
        if (clip != null && prepared) Tick();
    }

    @Override protected void onDestroy() {
        stopTicker();
        persist(true);
        releaseVideo();
        if (voice != null) voice.shutdown();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- tiny UI kit

    private void column() {
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(ThemeManager.palette(this).bg);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(pad, ThemeManager.dp(this, 8), pad, ThemeManager.dp(this, 28));
        scroll.addView(body);
        setContentView(scroll);
        ViewCompat.setOnApplyWindowInsetsListener(scroll, (v, insets) -> {
            var bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
    }

    private LinearLayout row() {
        var row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, ThemeManager.dp(this, 4), 0, ThemeManager.dp(this, 4));
        body.addView(row, params);
        return row;
    }

    private TextView label(LinearLayout parent, String text, int size, int color) {
        var view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(ThemeManager.dp(this, 2), ThemeManager.dp(this, 4),
                ThemeManager.dp(this, 2), ThemeManager.dp(this, 4));
        parent.addView(view, parent.getOrientation() == LinearLayout.VERTICAL ? -1 : -2, -2);
        return view;
    }

    private TextView button(LinearLayout parent, String text, boolean primary, Runnable action) {
        var view = new TextView(this);
        view.setText(text);
        view.setTextSize(15);
        view.setTextColor(primary ? onPrimary : ink);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(ThemeManager.dp(this, 46));
        view.setBackground(ThemeManager.pill(this,
                primary ? ThemeManager.color(this, R.attr.wfPrimary) : ThemeManager.palette(this).card, 0));
        view.setOnClickListener(v -> action.run());
        var params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(ThemeManager.dp(this, 3), 0, ThemeManager.dp(this, 3), 0);
        parent.addView(view, params);
        return view;
    }
}
