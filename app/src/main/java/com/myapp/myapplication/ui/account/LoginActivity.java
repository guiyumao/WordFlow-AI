package com.myapp.myapplication.ui.account;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.animation.AnimationUtils;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.myapp.myapplication.MainActivity;
import com.myapp.myapplication.R;
import com.myapp.myapplication.core.session.AccountSession;
import com.myapp.myapplication.core.session.AccountStore;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.data.remote.dto.AuthDtos;
import com.myapp.myapplication.databinding.ActivityLoginBinding;

public class LoginActivity extends AppCompatActivity {

    /** 等系统窗口转场结束再播入场，避免动画被窗口淡入吞掉。 */
    private static final long ENTRANCE_DELAY_MS = 200L;

    private ActivityLoginBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.install(this);
        super.onCreate(savedInstanceState);
        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        ThemeManager.applyChrome(this);
        playEntrance();

        binding.tvServerInfo.setText(AccountSession.currentServer(this));
        binding.btnGoRegister.setOnClickListener(v ->
                startActivity(new android.content.Intent(this, RegisterActivity.class)));
        binding.btnTestServer.setOnClickListener(v ->
                AccountSession.pingServer(this, new AccountSession.ResultCallback<>() {
                    @Override
                    public void onSuccess(String data) {
                        binding.tvServerInfo.setText(data);
                    }

                    @Override
                    public void onError(String message) {
                        binding.tvServerInfo.setText(message);
                    }
                }));
        binding.btnLogin.setOnClickListener(v -> submit());
    }

    /**
     * 逐项入场：layoutAnimation 在窗口首帧就播完，正好被系统 Activity 转场盖住，
     * 所以先隐藏表单容器，等转场结束再挂控制器重播；
     * 「减少动态效果」开关打开或系统关闭动画时，直接显示静态内容。
     */
    private void playEntrance() {
        boolean motion = ThemeManager.motionEnabled(this)
                && android.animation.ValueAnimator.areAnimatorsEnabled();
        // 无论哪条分支都先摘掉 XML 上的控制器，保证只播一次、播在可见的时候。
        binding.formLogin.setLayoutAnimation(null);
        if (!motion) {
            return;
        }
        binding.formLogin.setAlpha(0f);
        binding.formLogin.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            binding.formLogin.setAlpha(1f);
            binding.formLogin.setLayoutAnimation(
                    AnimationUtils.loadLayoutAnimation(this, R.anim.wf_layout_fade_up));
            binding.formLogin.scheduleLayoutAnimation();
        }, ENTRANCE_DELAY_MS);
    }

    private void submit() {
        String username = binding.etUsername.getText() == null ? ""
                : binding.etUsername.getText().toString().trim();
        String password = binding.etPassword.getText() == null ? ""
                : binding.etPassword.getText().toString();
        if (TextUtils.isEmpty(username) || password.length() < 8) {
            Toast.makeText(this, "请输入用户名和至少 8 位密码", Toast.LENGTH_SHORT).show();
            return;
        }
        binding.btnLogin.setEnabled(false);
        AccountSession.login(this, username, password, new AccountSession.ResultCallback<>() {
            @Override
            public void onSuccess(AuthDtos.AuthData data) {
                Toast.makeText(LoginActivity.this,
                        "已登录：" + data.user.username + "，本账号使用独立本地数据", Toast.LENGTH_LONG).show();
                restartUi();
            }

            @Override
            public void onError(String message) {
                binding.btnLogin.setEnabled(true);
                Toast.makeText(LoginActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void restartUi() {
        android.content.Intent intent = new android.content.Intent(this, MainActivity.class);
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finishAffinity();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (AccountStore.get(this).hasSession()) {
            binding.tvServerInfo.setText("当前已登录：" + AccountSession.username(this)
                    + " · " + AccountSession.currentServer(this));
        }
    }
}
