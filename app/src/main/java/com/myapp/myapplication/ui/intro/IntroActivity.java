package com.myapp.myapplication.ui.intro;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.myapp.myapplication.MainActivity;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.databinding.ActivityIntroBinding;
import com.myapp.myapplication.ui.account.LoginActivity;
import com.myapp.myapplication.worker.CheckInReminder;

/**
 * 首次启动的产品介绍首屏，参考豆包官网落地页的信息结构。
 *
 * <p>它是「首屏」而不是「闸门」：{@link #shouldShow} 只在第一次启动时为真，
 * 显示时立即记下已看过，跳过、登录、返回都不会再次强拦。通知点开与指定 tab 的
 * 深链也会跳过介绍，避免打断已有入口。</p>
 */
public class IntroActivity extends AppCompatActivity {

    private static final String PREFS = "wf_intro";
    private static final String KEY_SEEN = "seen";

    private ActivityIntroBinding binding;

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** @return true only for an ordinary first launch that has never seen the introduction. */
    public static boolean shouldShow(Context context, Intent intent) {
        if (prefs(context).getBoolean(KEY_SEEN, false)) return false;
        return !isDeepLink(intent);
    }

    /**
     * A reminder deep link or a named tab means the user asked for something specific, so the
     * introduction must stay out of the way. Callers have to read this <em>before</em>
     * {@code MainActivity.handleDeepLink} consumes the extras.
     */
    public static boolean isDeepLink(Intent intent) {
        if (intent == null) return false;
        if (intent.getBooleanExtra(CheckInReminder.EXTRA_OPEN_CHECKIN, false)) return true;
        return intent.getIntExtra(MainActivity.EXTRA_NAV_TARGET, 0) != 0;
    }

    public static void markSeen(Context context) {
        prefs(context).edit().putBoolean(KEY_SEEN, true).apply();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityIntroBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        ThemeManager.applyChrome(this);

        View content = binding.introContent;
        final int padTop = content.getPaddingTop();
        final int padBottom = content.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), padTop + bars.top, v.getPaddingRight(), padBottom + bars.bottom);
            return insets;
        });

        // Reduced motion or the in-app switch turns the staggered entrance off entirely.
        if (!ThemeManager.motionEnabled(this)) binding.introContent.setLayoutAnimation(null);

        markSeen(this);

        binding.btnSkip.setOnClickListener(v -> finish());
        binding.btnStart.setOnClickListener(v -> openLogin());
        binding.btnClose.setOnClickListener(v -> openLogin());
        binding.btnFeature.setOnClickListener(v -> {
            int target = Math.max(0, binding.sectionHow.getTop() - ThemeManager.dp(this, 12));
            if (ThemeManager.motionEnabled(this)) binding.rootScroll.smoothScrollTo(0, target);
            else binding.rootScroll.scrollTo(0, target);
        });
    }

    private void openLogin() {
        startActivity(new Intent(this, LoginActivity.class));
        finish();
    }
}
