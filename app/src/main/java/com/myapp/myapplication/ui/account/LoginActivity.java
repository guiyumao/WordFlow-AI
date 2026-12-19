package com.myapp.myapplication.ui.account;

import android.os.Bundle;
import android.text.TextUtils;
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

    private ActivityLoginBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.install(this);
        super.onCreate(savedInstanceState);
        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        ThemeManager.applyChrome(this);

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
