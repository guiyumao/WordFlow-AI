package com.myapp.myapplication.ui.vocabulary;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.work.BackoffPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.myapp.myapplication.R;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.session.AccountStore;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.utils.TtsHelper;
import com.myapp.myapplication.data.local.entity.SavedSentenceEntity;
import com.myapp.myapplication.data.local.entity.WordNoteEntity;
import com.myapp.myapplication.worker.PersonalContentSync;
import com.myapp.myapplication.worker.SyncWorker;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 句库 / 笔记统一浏览页：按 {@link #EXTRA_TYPE} 加载本地收藏例句或学习笔记。
 * 例句点击朗读，长按删除；笔记长按删除。P1-1：标题下方显示云端同步状态，并可手动触发同步。
 */
public class PersonalContentActivity extends AppCompatActivity {

    public static final String EXTRA_TYPE = "extra_type";
    public static final String TYPE_SENTENCE = "sentence";
    public static final String TYPE_NOTE = "note";
    /** 固定行数：返回、标题、空态、计数、同步状态、立即同步；列表从这一行之后开始。 */
    private static final int FIXED_ROWS = 6;
    /** 「刚刚」的时间窗口。 */
    private static final long JUST_NOW_MS = 60_000L;
    /**
     * 手动同步提交后重新读取列表与状态的时间点。Worker 结束时（成功或失败）会写
     * sync.personal.lastStatus / lastRunAt，所以 1.5s / 4s / 8s 三次刷新足以覆盖常规耗时，
     * 避免同步完成后列表仍停留在旧内容。
     */
    private static final long[] SYNC_REFRESH_DELAYS_MS = { 1_500L, 4_000L, 8_000L };
    /** 手动任务只设退避：首次执行不受退避影响；失败重试时每轮间隔 10s，避免无约束时空转。 */
    private static final long SYNC_RETRY_BACKOFF_SECONDS = 10L;

    private LinearLayout container;
    private TextView emptyView;
    private TextView countView;
    private TextView syncStatusView;
    private TextView syncNowView;
    private TtsHelper ttsHelper;
    private String type;
    /** 最近一次真正渲染的列表指纹：相同则跳过重建，避免同步后的多次刷新让列表闪烁/跳滚动。 */
    private String renderedSignature = "";
    /** 承载同步后的延时刷新，onDestroy 时统一取消。 */
    private final android.os.Handler refreshHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());

    public static Intent intentFor(Context context, String type) {
        Intent intent = new Intent(context, PersonalContentActivity.class);
        intent.putExtra(EXTRA_TYPE, type);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        type = getIntent().getStringExtra(EXTRA_TYPE);
        if (TextUtils.isEmpty(type)) {
            type = TYPE_SENTENCE;
        }
        ttsHelper = new TtsHelper(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(14);
        container.setPadding(pad, pad, pad, pad);

        TextView back = new TextView(this);
        back.setText("← 返回");
        back.setTextColor(themeColor(R.attr.wfTextPrimary));
        back.setTextSize(15);
        back.setPadding(0, dp(6), 0, dp(12));
        back.setOnClickListener(v -> finish());
        container.addView(back);

        TextView title = new TextView(this);
        title.setText(TYPE_NOTE.equals(type) ? "我的笔记" : "句库");
        title.setTextColor(themeColor(R.attr.wfTextPrimary));
        title.setTextSize(22);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(14));
        container.addView(title);

        emptyView = new TextView(this);
        emptyView.setTextColor(themeColor(R.attr.wfTextSecondary));
        emptyView.setTextSize(14);
        emptyView.setPadding(0, dp(24), 0, 0);
        emptyView.setVisibility(android.view.View.GONE);
        container.addView(emptyView);

        countView = new TextView(this);
        countView.setTextColor(themeColor(R.attr.wfTextSecondary));
        countView.setTextSize(12);
        countView.setPadding(0, 0, 0, dp(10));
        countView.setVisibility(android.view.View.GONE);
        countView.setTag("personal_count");
        container.addView(countView);

        syncStatusView = new TextView(this);
        syncStatusView.setTextColor(themeColor(R.attr.wfTextSecondary));
        syncStatusView.setTextSize(12);
        syncStatusView.setTag("personal_sync_status");
        syncStatusView.setText("正在读取同步状态…");
        container.addView(syncStatusView);

        syncNowView = new TextView(this);
        syncNowView.setText("立即同步");
        syncNowView.setTextColor(themeColor(R.attr.wfAccent));
        syncNowView.setTextSize(13);
        syncNowView.setPadding(0, dp(6), 0, dp(10));
        syncNowView.setTag("personal_sync_now");
        syncNowView.setOnClickListener(v -> requestManualSync());
        container.addView(syncNowView);

        scroll.addView(container);
        setContentView(scroll);

        loadContent();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshSyncStatus();
        // 后台同步（周期任务或返回页面前的完成）落库后，回到页面也要显示最新列表。
        loadContent();
    }

    /** 只读快照：后台读库，回主线程刷新状态行与按钮文案。 */
    private void refreshSyncStatus() {
        if (syncStatusView == null) return;
        var app = (WordFlowApp) getApplication();
        var db = app.getDatabase();
        var pool = app.getAppExecutors();
        pool.diskIO().execute(() -> {
            PersonalContentSync.SyncStatus status = PersonalContentSync.lastSyncStatus(db);
            boolean loggedIn = AccountStore.get(this).hasSession();
            pool.mainThread().execute(() -> {
                if (isFinishing() || isDestroyed() || syncStatusView == null) return;
                renderSyncStatus(status, loggedIn);
            });
        });
    }

    private void renderSyncStatus(PersonalContentSync.SyncStatus status, boolean loggedIn) {
        int pending = status.pendingTotal();
        if (!loggedIn) {
            syncStatusView.setText(pending > 0
                    ? "未登录，仅本机保存 · 有 " + pending + " 条待同步"
                    : "未登录，仅本机保存");
            syncNowView.setVisibility(android.view.View.GONE);
            return;
        }
        syncNowView.setVisibility(android.view.View.VISIBLE);
        if (status.lastRunFailed()) {
            String reason = status.lastError.isEmpty() ? "" : "：" + status.lastError;
            String text = "上次同步失败，点击重试" + reason;
            if (pending > 0) text += " · 有 " + pending + " 条待同步";
            syncStatusView.setText(text);
            syncNowView.setText("立即重试");
            return;
        }
        if (status.neverSynced()) {
            syncStatusView.setText(pending > 0
                    ? "有 " + pending + " 条待同步"
                    : "尚未同步到云端");
            syncNowView.setText("立即同步");
            return;
        }
        String text = "已同步 " + relativeTime(status.lastRunAt);
        if (pending > 0) text += " · 有 " + pending + " 条待同步";
        syncStatusView.setText(text);
        syncNowView.setText("立即同步");
    }

    private String relativeTime(long timestamp) {
        long now = System.currentTimeMillis();
        if (timestamp <= 0L) return "—";
        if (now - timestamp < JUST_NOW_MS && timestamp <= now + JUST_NOW_MS) return "刚刚";
        return new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(timestamp));
    }

    /**
     * 手动触发一次完整同步：走 SyncWorker，账号/会话/scope 校验仍由它自己负责。
     * 这里故意不设网络约束：局域网 / 模拟器 partialConnectivity 下系统网络判定为「无外网」，
     * 设了 NetworkType.CONNECTED 会永远被 WorkManager 取消、既不上传也不报错。用户显式点击
     * 就应立即尝试，后端不可达时 PersonalContentSync 会记 599 及原因，页面显示失败并可重试。
     */
    private void requestManualSync() {
        AccountStore store = AccountStore.get(this);
        if (!store.hasSession()) {
            Toast.makeText(this, "请先登录后再同步到云端", Toast.LENGTH_SHORT).show();
            return;
        }
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SyncWorker.class)
                .setInputData(SyncWorker.input(this))
                .setBackoffCriteria(BackoffPolicy.LINEAR, SYNC_RETRY_BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build();
        WorkManager.getInstance(this).enqueueUniqueWork(SyncWorker.MANUAL_WORK + "-personal",
                ExistingWorkPolicy.REPLACE, request);
        Toast.makeText(this, "同步任务已提交", Toast.LENGTH_SHORT).show();
        schedulePostSyncRefresh();
    }

    /**
     * 手动同步后的自动刷新：状态行与列表一起重读，避免只更新状态、列表还是旧数据。
     * 多次点击时先清掉上一轮排期，只保留最后一次。
     */
    private void schedulePostSyncRefresh() {
        refreshHandler.removeCallbacksAndMessages(null);
        for (long delayMs : SYNC_REFRESH_DELAYS_MS) {
            refreshHandler.postDelayed(() -> {
                if (isFinishing() || isDestroyed()) return;
                refreshSyncStatus();
                loadContent();
            }, delayMs);
        }
    }

    private void loadContent() {
        var app = (WordFlowApp) getApplication();
        var db = app.getDatabase();
        var pool = app.getAppExecutors();
        pool.diskIO().execute(() -> {
            List<?> rows = TYPE_NOTE.equals(type)
                    ? db.wordNoteDao().listAllSync()
                    : db.savedSentenceDao().listAllSync();
            pool.mainThread().execute(() -> {
                if (isFinishing() || isDestroyed()) return;
                render(rows);
            });
        });
    }

    private void render(List<?> rows) {
        // 同步后的多次刷新只有内容真的变了才重建列表，避免卡片闪烁、滚动位置被重置。
        String signature = signatureOf(rows);
        if (signature.equals(renderedSignature)) return;
        renderedSignature = signature;
        // 清掉除返回/标题/空状态/计数提示/同步状态/立即同步外的旧行
        int keep = FIXED_ROWS;
        while (container.getChildCount() > keep) {
            container.removeViewAt(keep);
        }
        if (rows == null || rows.isEmpty()) {
            emptyView.setVisibility(android.view.View.VISIBLE);
            emptyView.setText(TYPE_NOTE.equals(type)
                    ? "还没有笔记。打开一个词的详情页，点「记笔记」写下备忘。"
                    : "还没有收藏例句。在词详情页的例句上点「收藏到句库」即可。");
            countView.setVisibility(android.view.View.GONE);
            return;
        }
        emptyView.setVisibility(android.view.View.GONE);
        countView.setVisibility(android.view.View.VISIBLE);
        countView.setText(TYPE_NOTE.equals(type)
                ? "共 " + rows.size() + " 条 · 长按卡片可删除"
                : "共 " + rows.size() + " 句 · 点「朗读例句」听发音，长按卡片可删除");
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
        for (Object row : rows) {
            if (row instanceof SavedSentenceEntity) {
                container.addView(sentenceRow((SavedSentenceEntity) row, fmt));
            } else if (row instanceof WordNoteEntity) {
                container.addView(noteRow((WordNoteEntity) row, fmt));
            }
        }
    }

    /** 列表指纹：类型 + 每行的 id / 同步状态 / 时间戳 / 内容哈希；顺序敏感（列表按时间排序）。 */
    private String signatureOf(List<?> rows) {
        StringBuilder sb = new StringBuilder(type).append('#');
        if (rows == null) return sb.append("null").toString();
        for (Object row : rows) {
            if (row instanceof SavedSentenceEntity) {
                SavedSentenceEntity entity = (SavedSentenceEntity) row;
                sb.append(entity.id).append(':').append(entity.syncStatus).append(':')
                        .append(entity.createdAt).append(':').append(TextUtils.isEmpty(entity.sentenceEn) ? 0 : entity.sentenceEn.hashCode())
                        .append(':').append(TextUtils.isEmpty(entity.sentenceZh) ? 0 : entity.sentenceZh.hashCode())
                        .append(';');
            } else if (row instanceof WordNoteEntity) {
                WordNoteEntity entity = (WordNoteEntity) row;
                sb.append(entity.id).append(':').append(entity.syncStatus).append(':')
                        .append(entity.updatedAt).append(':')
                        .append(TextUtils.isEmpty(entity.content) ? 0 : entity.content.hashCode()).append(';');
            }
        }
        return sb.toString();
    }

    private LinearLayout sentenceRow(SavedSentenceEntity row, SimpleDateFormat fmt) {
        LinearLayout card = card();
        TextView wordTag = new TextView(this);
        wordTag.setText(row.wordText);
        wordTag.setTextColor(themeColor(R.attr.wfAccent));
        wordTag.setTextSize(12);
        card.addView(wordTag);

        TextView en = new TextView(this);
        en.setText(row.sentenceEn);
        en.setTextColor(themeColor(R.attr.wfTextPrimary));
        en.setTextSize(15);
        en.setPadding(0, dp(6), 0, 0);
        card.addView(en);

        if (!TextUtils.isEmpty(row.sentenceZh)) {
            TextView zh = new TextView(this);
            zh.setText(row.sentenceZh);
            zh.setTextColor(themeColor(R.attr.wfTextSecondary));
            zh.setTextSize(13);
            zh.setPadding(0, dp(4), 0, 0);
            card.addView(zh);
        }

        TextView action = new TextView(this);
        action.setText("▶ 朗读例句");
        action.setTextColor(themeColor(R.attr.wfAccent));
        action.setTextSize(13);
        action.setPadding(0, dp(10), 0, 0);
        action.setOnClickListener(v -> ttsHelper.speakUs(row.sentenceEn));
        card.addView(action);

        card.setOnLongClickListener(v -> {
            confirmDelete("删除这条例句？", () -> {
                var db = ((WordFlowApp) getApplication()).getDatabase();
                ((WordFlowApp) getApplication()).getAppExecutors().diskIO().execute(() -> {
                    com.myapp.myapplication.worker.PersonalContentSync.queueSentenceDelete(db, row.id);
                    db.savedSentenceDao().deleteById(row.id);
                });
                loadContent();
            });
            return true;
        });
        return card;
    }

    private LinearLayout noteRow(WordNoteEntity row, SimpleDateFormat fmt) {
        LinearLayout card = card();
        TextView head = new TextView(this);
        head.setText(row.wordText + "  ·  " + fmt.format(new Date(row.updatedAt)));
        head.setTextColor(themeColor(R.attr.wfAccent));
        head.setTextSize(12);
        card.addView(head);

        TextView content = new TextView(this);
        content.setText(row.content);
        content.setTextColor(themeColor(R.attr.wfTextPrimary));
        content.setTextSize(15);
        content.setPadding(0, dp(6), 0, 0);
        card.addView(content);

        card.setOnLongClickListener(v -> {
            confirmDelete("删除这条笔记？", () -> {
                var db = ((WordFlowApp) getApplication()).getDatabase();
                ((WordFlowApp) getApplication()).getAppExecutors().diskIO().execute(() -> {
                    com.myapp.myapplication.worker.PersonalContentSync.queueNoteDelete(db, row.id);
                    db.wordNoteDao().deleteById(row.id);
                });
                loadContent();
            });
            return true;
        });
        return card;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_glass_card);
        int pad = dp(12);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private void confirmDelete(String message, Runnable onConfirm) {
        new AlertDialog.Builder(this)
                .setMessage(message)
                .setPositiveButton("删除", (d, w) -> onConfirm.run())
                .setNegativeButton("取消", null)
                .show();
    }

    private int dp(int value) {
        return ThemeManager.dp(this, value);
    }

    private int themeColor(int attr) {
        return ThemeManager.color(this, attr);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        refreshHandler.removeCallbacksAndMessages(null);
        if (ttsHelper != null) {
            ttsHelper.shutdown();
        }
    }
}
