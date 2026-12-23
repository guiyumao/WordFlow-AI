package com.myapp.myapplication.ui.account;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.work.BackoffPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.myapp.myapplication.R;
import com.myapp.myapplication.core.session.AccountScope;
import com.myapp.myapplication.core.session.AccountSession;
import com.myapp.myapplication.core.session.AccountStore;
import com.myapp.myapplication.worker.SyncWorker;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.databinding.ActivityAccountSyncBinding;

import java.util.Map;
import java.util.concurrent.TimeUnit;
import com.myapp.myapplication.core.ui.WfBottomSheet;
import com.myapp.myapplication.data.remote.api.AuthApi;
import com.myapp.myapplication.data.remote.dto.AuthDtos;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class SyncCenterActivity extends AppCompatActivity {

    private ActivityAccountSyncBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.install(this);
        super.onCreate(savedInstanceState);
        binding = ActivityAccountSyncBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        ThemeManager.applyChrome(this);

        binding.btnLogin.setText(R.string.account_login_action);
        binding.btnLogin.setOnClickListener(v ->
                startActivity(new Intent(this, LoginActivity.class)));
        binding.manageDevices.setOnClickListener(v -> {
            var sheet = new WfBottomSheet(this, "登录设备");
            sheet.show();
            loadDevices(sheet);
            sheet.setOnDismissListener(dialog -> { if (request != null) request.cancel(); });
        });
        binding.btnSyncNow.setOnClickListener(v -> enqueueManualSync());
        binding.btnLogout.setOnClickListener(v -> confirmLogout());
        binding.btnClaimLegacy.setOnClickListener(v -> claimLegacy());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        AccountStore store = AccountStore.get(this);
        boolean loggedIn = store.hasSession();
        binding.tvAccount.setText(getString(R.string.sync_center_account) + "："
                + (loggedIn ? store.username() + "（ID " + store.userId() + "）"
                : getString(R.string.account_logged_out)));
        binding.tvServer.setText(getString(R.string.sync_center_server) + "："
                + AccountSession.currentServer(this));
        binding.tvDevice.setText(getString(R.string.sync_center_device) + "："
                + store.deviceId());
        binding.manageDevices.setVisibility(loggedIn ? android.view.View.VISIBLE : android.view.View.GONE);
        binding.btnSyncNow.setEnabled(loggedIn && store.bound(AccountSession.currentServer(this),store.epoch()));
        binding.btnLogin.setVisibility(loggedIn ? android.view.View.GONE : android.view.View.VISIBLE);
        binding.btnLogout.setVisibility(loggedIn ? android.view.View.VISIBLE : android.view.View.GONE);
        binding.btnClaimLegacy.setVisibility(loggedIn ? android.view.View.VISIBLE : android.view.View.GONE);

        if (!loggedIn) {
            binding.tvPending.setText(getString(R.string.sync_center_pending) + "：本地访客数据");
            binding.tvSyncState.setText(getString(R.string.sync_center_offline));
            return;
        }
        if (!binding.btnSyncNow.isEnabled()) {
            binding.tvSyncState.setText("当前为旧会话或服务器已变更。旧库保留在本机，请先导出备份，再退出并重新登录。");
            binding.manageDevices.setEnabled(false);
            return;
        }
        syncStatus();
        AccountSession.pingServer(this, new AccountSession.ResultCallback<>() {
            @Override
            public void onSuccess(String data) {
                binding.tvServer.setText(getString(R.string.sync_center_server) + "："
                        + AccountSession.currentServer(SyncCenterActivity.this) + "\n" + data);
            }

            @Override
            public void onError(String message) {
                binding.tvSyncState.setText(getString(R.string.sync_center_offline) + "（" + message + "）");
            }
        });
    }

    private Call<?> request;

    private AuthApi devicesApi() {
        return com.myapp.myapplication.core.network.RetrofitClient.createService(
                ((com.myapp.myapplication.WordFlowApp)getApplication()).getDatabase().userSettingDao(), AuthApi.class);
    }

    private <T> void send(WfBottomSheet sheet, Call<AuthDtos.Envelope<T>> call,
                          java.util.function.Consumer<T> done) {
        request = call;
        sheet.body.removeAllViews();
        sheet.row("正在连接…",null);
        call.enqueue(new Callback<>() {
            private boolean active() {
                return !isDestroyed() && !isFinishing() && sheet.isShowing() && request == call;
            }
            @Override public void onResponse(Call<AuthDtos.Envelope<T>> c, Response<AuthDtos.Envelope<T>> r) {
                if (!active()) return;
                if (!r.isSuccessful() || r.body()==null || r.body().code!=0 || r.body().data==null) {
                    onFailure(c,new java.io.IOException());
                    return;
                }
                sheet.body.removeAllViews();
                done.accept(r.body().data);
            }
            @Override public void onFailure(Call<AuthDtos.Envelope<T>> c, Throwable t) {
                if (!active()) return;
                sheet.body.removeAllViews();
                sheet.row("请求失败，请检查登录与网络。点此重新加载列表", () -> loadDevices(sheet));
            }
        });
    }

    private void loadDevices(WfBottomSheet sheet) {
        send(sheet, devicesApi().devices(), rows -> {
            if (rows.isEmpty()) sheet.row("暂无设备记录",null);
            for (var row : rows) {
                boolean current = AccountStore.get(this).deviceId().equals(row.deviceId);
                boolean active = "active".equals(row.status);
                String name = row.deviceName == null || row.deviceName.isEmpty() ? row.platform : row.deviceName;
                String seen = java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(row.lastSeenAt));
                sheet.row(name + (current ? " · 本机" : "") + " · " + (active ? "已登录" : "已退出")
                        + "\n最近活跃  " + seen, null);
                if (!current && active) sheet.row("退出此设备", () ->
                        new AlertDialog.Builder(this).setTitle("退出 " + name + "？")
                                .setMessage("此设备上的所有会话都将失效。")
                                .setNegativeButton("取消", null)
                                .setPositiveButton("退出设备", (d,w) ->
                                        send(sheet,devicesApi().revokeDevice(row.deviceId),result -> loadDevices(sheet)))
                                .show());
            }
        });
    }

    @Override protected void onDestroy() {
        if (request != null) request.cancel();
        super.onDestroy();
    }

    private static String number(Map<?,?> values,String key) {
        return values.get(key) instanceof Number n ? Long.toString(n.longValue()) : "—";
    }

    private void syncStatus() {
        com.myapp.myapplication.WordFlowApp app =
                (com.myapp.myapplication.WordFlowApp) getApplicationContext();
        // Must go through the authenticated client: createAuthService intentionally has no
        // Authorization interceptor (it is only for login/register/refresh), so using it here
        // made every /sync/status call return 401 even for a logged-in user.
        com.myapp.myapplication.core.network.RetrofitClient
                .createService(app.getDatabase().userSettingDao(),
                        com.myapp.myapplication.data.remote.api.AuthApi.class)
                .syncStatus().enqueue(new retrofit2.Callback<>() {
                    @Override
                    public void onResponse(retrofit2.Call<com.myapp.myapplication.data.remote.dto.AuthDtos.Envelope<Map<String, Object>>> call,
                                           retrofit2.Response<com.myapp.myapplication.data.remote.dto.AuthDtos.Envelope<Map<String, Object>>> response) {
                        Map<String, Object> data = response.body() == null ? null : response.body().data;
                        if (data == null) return;
                        Object counts = data.get("counts");
                        String summary = "";
                        if (counts instanceof Map<?,?> values) {
                            summary = "签到 " + number(values,"checkins") + " 天 · 词汇进度 " + number(values,"progress")
                                    + " 条\n复习 " + number(values,"review_logs") + " 条 · 试卷 "
                                    + number(values,"exam_attempts") + " 份 · 错题 " + number(values,"wrong_questions") + " 道";
                        }
                        binding.tvPending.setText(getString(R.string.sync_center_pending) + "："
                                + summary + "\n服务端游标：" + number(data,"cursor"));
                        binding.tvSyncState.setText("服务端统计 · 签到支持双向同步，其他记录仅上传");
                    }

                    @Override
                    public void onFailure(retrofit2.Call<com.myapp.myapplication.data.remote.dto.AuthDtos.Envelope<Map<String, Object>>> call,
                                          Throwable t) {
                        binding.tvSyncState.setText(getString(R.string.sync_center_offline));
                    }
                });
    }

    private void enqueueManualSync() {
        // 手动同步不设网络约束：局域网 / partialConnectivity 下系统判定「无外网」会把任务一直
        // 取消掉，用户点了却没上传也没报错。这里改为立即尝试，失败由 SyncWorker 返回 retry，
        // 退避 10s（只在重试时生效，不延迟首次执行）；账号/epoch/scope 校验仍在 SyncWorker 内。
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SyncWorker.class)
                .setInputData(SyncWorker.input(this))
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10L, TimeUnit.SECONDS)
                .build();
        WorkManager.getInstance(this).enqueueUniqueWork(SyncWorker.MANUAL_WORK,
                ExistingWorkPolicy.REPLACE, request);
        Toast.makeText(this, "已提交同步任务", Toast.LENGTH_SHORT).show();
        binding.tvSyncState.setText("同步任务已提交，完成后自动刷新服务端状态…");
        String epoch = AccountStore.get(this).epoch();
        WorkManager.getInstance(this).getWorkInfoByIdLiveData(request.getId()).observe(this, info -> {
            if (info == null || !epoch.equals(AccountStore.get(this).epoch())) return;
            switch (info.getState()) {
                case SUCCEEDED:
                    binding.tvSyncState.setText("同步任务已完成，正在核对服务端记录");
                    syncStatus();
                    break;
                case ENQUEUED:
                    binding.tvSyncState.setText(info.getRunAttemptCount() > 0 ? "等待重试" : "排队中，等待网络");
                    break;
                case RUNNING: binding.tvSyncState.setText("正在同步签到与本机变更…"); break;
                case FAILED: binding.tvSyncState.setText("同步失败，请检查登录与服务器"); break;
                case CANCELLED: binding.tvSyncState.setText("同步已取消"); break;
                default: break;
            }
        });
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
                .setTitle("退出当前账号")
                .setMessage("退出后本机将回到访客数据库，当前账号的本地学习数据会保留在独立文件中，不会与其它账号混用。")
                .setPositiveButton("退出", (dialog, which) -> AccountSession.logout(this,
                        new AccountSession.ResultCallback<>() {
                            @Override
                            public void onSuccess(Boolean data) {
                                Toast.makeText(SyncCenterActivity.this, "已退出，回到访客模式",
                                        Toast.LENGTH_SHORT).show();
                                restartUi();
                            }

                            @Override
                            public void onError(String message) {
                                Toast.makeText(SyncCenterActivity.this, message, Toast.LENGTH_LONG).show();
                            }
                        }))
                .setNegativeButton("取消", null)
                .show();
    }

    private void claimLegacy() {
        if (!AccountScope.hasGuestDatabase(this)) {
            Toast.makeText(this,"本机没有访客记录",Toast.LENGTH_SHORT).show();
            return;
        }
        var app = (com.myapp.myapplication.WordFlowApp)getApplication();
        var store = AccountStore.get(this);
        String epoch = store.epoch();
        if (!store.bound(AccountSession.currentServer(this),epoch)) {
            Toast.makeText(this,"请重新登录后认领",Toast.LENGTH_SHORT).show();
            return;
        }
        var db = app.getDatabase();
        var prefs = ThemeManager.preferences(this);
        var target = new com.myapp.myapplication.data.repository.LearningBackupRepository(db,prefs);
        binding.btnClaimLegacy.setEnabled(false);
        app.getAppExecutors().diskIO().execute(() -> {
            var guest = com.myapp.myapplication.data.local.db.AppDatabase.openGuestForClaim(app);
            try {
                var bytes = new java.io.ByteArrayOutputStream();
                new com.myapp.myapplication.data.repository.LearningBackupRepository(guest,prefs).write(bytes);
                byte[] snapshot = bytes.toByteArray();
                var preview = target.previewMerge(new java.io.ByteArrayInputStream(snapshot));
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing() || !epoch.equals(store.epoch())) return;
                    binding.btnClaimLegacy.setEnabled(true);
                    var dialog = new AlertDialog.Builder(this).setTitle("合并访客记录到 " + store.username())
                            .setMessage(preview.summary() + "\n原访客库会保留。合并后记录可随当前账号上传，请确认记录属于你。")
                            .setNegativeButton("取消",null);
                    if (preview.plan.hasChanges()) dialog.setPositiveButton("确认合并",(d,w) -> {
                        binding.btnClaimLegacy.setEnabled(false);
                        app.getAppExecutors().diskIO().execute(() -> {
                            if (!epoch.equals(store.epoch())) return;
                            try {
                                var merged = target.merge(new java.io.ByteArrayInputStream(snapshot));
                                app.getCheckInRepository().refreshSummary(null);
                                claimResult(epoch,merged.summary());
                            } catch (Exception error) { claimResult(epoch,"合并失败，原访客记录保留"); }
                        });
                    });
                    dialog.show();
                });
            } catch (Exception error) { claimResult(epoch,"无法读取访客记录，请检查本机备份"); }
            finally { guest.close(); }
        });
    }

    private void claimResult(String epoch,String message) {
        runOnUiThread(() -> {
            if (isDestroyed() || isFinishing() || !epoch.equals(AccountStore.get(this).epoch())) return;
            binding.btnClaimLegacy.setEnabled(true);
            new AlertDialog.Builder(this).setTitle("访客记录").setMessage(message)
                    .setPositiveButton("知道了",null).show();
        });
    }

    private void restartUi() {
        Intent intent = new Intent(this, com.myapp.myapplication.MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finishAffinity();
    }
}
