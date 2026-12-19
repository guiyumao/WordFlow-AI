package com.myapp.myapplication.ui.account;

import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.myapp.myapplication.MainActivity;
import com.myapp.myapplication.R;
import com.myapp.myapplication.core.session.AccountSession;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.data.remote.dto.AuthDtos;
import com.myapp.myapplication.databinding.ActivityRegisterBinding;

public class RegisterActivity extends AppCompatActivity {

    private ActivityRegisterBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.install(this);
        super.onCreate(savedInstanceState);
        binding = ActivityRegisterBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        ThemeManager.applyChrome(this);
        binding.btnRegister.setOnClickListener(v -> submit());
    }

    private void submit() {
        String username = binding.etUsername.getText() == null ? ""
                : binding.etUsername.getText().toString().trim();
        String password = binding.etPassword.getText() == null ? ""
                : binding.etPassword.getText().toString();
        String confirm = binding.etPasswordConfirm.getText() == null ? ""
                : binding.etPasswordConfirm.getText().toString();
        if (TextUtils.isEmpty(username)) {
            Toast.makeText(this, "用户名不能为空", Toast.LENGTH_SHORT).show();
            return;
        }
        if (password.length() < 8) {
            Toast.makeText(this, "密码至少 8 位", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!password.equals(confirm)) {
            Toast.makeText(this, "两次输入的密码不一致", Toast.LENGTH_SHORT).show();
            return;
        }
        binding.btnRegister.setEnabled(false);
        AccountSession.register(this, username, password, new AccountSession.ResultCallback<>() {
            @Override
            public void onSuccess(AuthDtos.AuthData data) {
                Toast.makeText(RegisterActivity.this, "注册成功，已进入账号：" + data.user.username,
                        Toast.LENGTH_LONG).show();
                android.content.Intent intent = new android.content.Intent(
                        RegisterActivity.this, MainActivity.class);
                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                        | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
                finishAffinity();
            }

            @Override
            public void onError(String message) {
                binding.btnRegister.setEnabled(true);
                Toast.makeText(RegisterActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }
}
