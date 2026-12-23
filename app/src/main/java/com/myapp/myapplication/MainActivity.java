package com.myapp.myapplication;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.NavigationUI;

import com.myapp.myapplication.databinding.ActivityMainBinding;
import com.myapp.myapplication.ui.checkin.CheckInCalendarActivity;
import com.myapp.myapplication.ui.intro.IntroActivity;
import com.myapp.myapplication.worker.CheckInReminder;
import com.myapp.myapplication.core.theme.ThemeManager;

/**
 * Single host activity managing the 5-tab bottom navigation skeleton.
 */
public class MainActivity extends AppCompatActivity {

    /** Menu item id of the bottom-navigation tab to select on launch. */
    public static final String EXTRA_NAV_TARGET = "nav_target";

    private ActivityMainBinding binding;
    private boolean immersive;
    private boolean openDesk;
    public void openStudyDesk() {
        openDesk=true;
        binding.bottomNav.setSelectedItemId(R.id.homeFragment);
    }
    public boolean consumeDesk() {
        boolean requested=openDesk;
        openDesk=false;
        return requested;
    }

    public void immersiveHome(boolean enabled) {
        immersive = enabled;
        if (binding == null) return;
        binding.bottomNav.setVisibility(enabled ? android.view.View.GONE : android.view.View.VISIBLE);
        ViewCompat.requestApplyInsets(binding.main);
        WindowCompat.getInsetsController(getWindow(), binding.main)
                .setAppearanceLightStatusBars(!enabled && !ThemeManager.currentType(this).dark);
        var lp=(androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)binding.navHostFragment.getLayoutParams();
        lp.bottomToTop=enabled ? -1 : R.id.bottom_nav;
        lp.bottomToBottom=enabled ? 0 : -1;
        binding.navHostFragment.setLayoutParams(lp);
        var colors=ThemeManager.palette(this);
        binding.bottomNav.setBackgroundColor(androidx.core.graphics.ColorUtils.setAlphaComponent(colors.navBg,
                enabled ? (colors.type.dark ? 125 : 210) : 226));
        ViewCompat.requestApplyInsets(binding.main);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.main, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, immersive ? 0 : systemBars.top, systemBars.right, 0);
            android.view.View scroll = v.findViewById(R.id.immersiveScroll);
            if (scroll != null) scroll.setPadding(0, immersive ? systemBars.top : 0, 0, immersive ? systemBars.bottom : 0);
            binding.bottomNav.setPadding(0, 0, 0, systemBars.bottom);
            return insets;
        });

        binding.bottomNav.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (b-t != ob-ot) ViewCompat.requestApplyInsets(binding.main);
        });
        immersiveHome(immersive);
        setupNavigation();
        // Deep links are read before handleDeepLink() consumes their extras.
        final boolean deepLinked = IntroActivity.isDeepLink(getIntent());
        handleDeepLink(getIntent());
        // First ordinary launch opens the product introduction on top; it closes back to this host.
        if (savedInstanceState == null && !deepLinked && IntroActivity.shouldShow(this, getIntent())) {
            startActivity(new Intent(this, IntroActivity.class));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDeepLink(intent);
    }

    private void handleDeepLink(Intent intent) {
        if (intent == null) {
            return;
        }
        if (intent.getBooleanExtra(CheckInReminder.EXTRA_OPEN_CHECKIN, false)) {
            intent.removeExtra(CheckInReminder.EXTRA_OPEN_CHECKIN);
            startActivity(new Intent(this, CheckInCalendarActivity.class));
            return;
        }
        // Lets a study task open the tab it belongs to instead of dropping the user on home.
        int navTarget = intent.getIntExtra(EXTRA_NAV_TARGET, 0);
        if (navTarget != 0) {
            intent.removeExtra(EXTRA_NAV_TARGET);
            binding.bottomNav.setSelectedItemId(navTarget);
        }
    }

    private void setupNavigation() {
        NavHostFragment navHostFragment = (NavHostFragment) getSupportFragmentManager()
                .findFragmentById(R.id.nav_host_fragment);
        if (navHostFragment != null) {
            NavController navController = navHostFragment.getNavController();
            NavigationUI.setupWithNavController(binding.bottomNav, navController);
            binding.bottomNav.setOnItemReselectedListener(item -> {});
            navController.addOnDestinationChangedListener((controller,destination,args) -> {
                if (destination.getId()!=R.id.homeFragment) immersiveHome(false);
                if (ThemeManager.motionEnabled(this)) {
                    binding.navHostFragment.setAlpha(.84f);
                    binding.navHostFragment.animate().alpha(1f).setDuration(150).start();
                }
            });
        }
    }
}
