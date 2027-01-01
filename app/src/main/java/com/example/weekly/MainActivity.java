package com.example.weekly;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.MenuItem;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.splashscreen.SplashScreen;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.example.weekly.data.sync.SyncCoordinator;
import com.example.weekly.ui.fragments.ProgressFragment;
import com.example.weekly.ui.fragments.RemainsFragment;
import com.example.weekly.ui.fragments.SettingsFragment;
import com.example.weekly.ui.fragments.SpleetFragment;
import com.example.weekly.ui.fragments.WeekFragment;
import com.example.weekly.ui.viewmodels.MainViewModel;
import com.example.weekly.utils.SettingsManager;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import javax.inject.Inject;

import dagger.hilt.android.AndroidEntryPoint;

@AndroidEntryPoint
public class MainActivity extends AppCompatActivity {
    
    @Inject
    SettingsManager settingsManager;

    @Inject
    SyncCoordinator syncCoordinator;
    
    private static final String STATE_ACTIVE_TAB_TAG = "active_tab_tag";
    private static final String TAG_WEEK = "tab_week";
    private static final String TAG_REMAINS = "tab_remains";
    private static final String TAG_SPLEET = "tab_spleet";
    private static final String TAG_PROGRESS = "tab_progress";
    private static final String TAG_SETTINGS = "tab_settings";

    private MainViewModel viewModel;
    private BottomNavigationView navView;
    private String activeTabTag;

    private final ActivityResultLauncher<String> requestPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (!isGranted) {
                    Toast.makeText(this, "Las notificaciones están desactivadas. No recibirás recordatorios.", Toast.LENGTH_LONG).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Instalar la Splash Screen antes de llamar a super.onCreate()
        SplashScreen splashScreen = SplashScreen.installSplashScreen(this);

        super.onCreate(savedInstanceState);

        // Aplicar el tema guardado (settingsManager ya está inyectado aquí)
        int savedTheme = settingsManager.getAppTheme();
        AppCompatDelegate.setDefaultNightMode(savedTheme);

        setContentView(R.layout.activity_main);

        viewModel = new ViewModelProvider(this).get(MainViewModel.class);

        navView = findViewById(R.id.bottom_navigation);
        navView.setOnItemSelectedListener(this::onNavigationItemSelected);

        if (savedInstanceState != null) {
            activeTabTag = savedInstanceState.getString(STATE_ACTIVE_TAB_TAG, TAG_WEEK);
        } else {
            handleIntent(getIntent());
        }

        // Inicializar canales de notificación (Migración y creación)
        com.example.weekly.utils.NotificationHelper.createNotificationChannels(this);

        checkNotificationPermission();
    }

    @Override
    protected void onResume() {
        super.onResume();
        syncCoordinator.syncAsync(true, null);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (activeTabTag != null) {
            outState.putString(STATE_ACTIVE_TAB_TAG, activeTabTag);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;

        if (intent.getBooleanExtra("ACTION_NAVIGATE_TO_TASK", false)) {
            long baseTimeMillis = intent.getLongExtra("BASE_TIME_MILLIS", 0);
            if (baseTimeMillis > 0) {
                LocalDate date = Instant.ofEpochMilli(baseTimeMillis)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate();

                navView.setSelectedItemId(R.id.nav_week);
                viewModel.navigateToDate(date);
            }
        } else if (intent.getBooleanExtra("ACTION_SCROLL_TO_TODAY", false)) {
            navView.setSelectedItemId(R.id.nav_week);
            viewModel.currentWeek();
            viewModel.toggleDayExpansion(LocalDate.now());
        } else if (activeTabTag == null) {
            navView.setSelectedItemId(R.id.nav_week);
        }
    }

    private void checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
    }

    private boolean onNavigationItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        String targetTag = null;

        if (id == R.id.nav_week) {
            targetTag = TAG_WEEK;
        } else if (id == R.id.nav_remains) {
            targetTag = TAG_REMAINS;
        } else if (id == R.id.nav_spleet) {
            targetTag = TAG_SPLEET;
        } else if (id == R.id.nav_progress) {
            targetTag = TAG_PROGRESS;
        } else if (id == R.id.nav_settings) {
            targetTag = TAG_SETTINGS;
        }

        return targetTag != null && switchTab(targetTag);
    }

    private boolean switchTab(@NonNull String targetTag) {
        if (targetTag.equals(activeTabTag) && getSupportFragmentManager().findFragmentByTag(targetTag) != null) {
            return true;
        }

        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        androidx.fragment.app.FragmentTransaction tx = fm.beginTransaction();

        if (activeTabTag != null) {
            Fragment current = fm.findFragmentByTag(activeTabTag);
            if (current != null && !current.isHidden()) {
                tx.hide(current);
            }
        }

        Fragment target = fm.findFragmentByTag(targetTag);
        if (target == null) {
            target = createFragmentForTag(targetTag);
            if (target == null) return false;
            tx.add(R.id.fragment_container, target, targetTag);
        } else {
            tx.show(target);
        }

        tx.commit();
        activeTabTag = targetTag;
        return true;
    }

    private Fragment createFragmentForTag(String tag) {
        switch (tag) {
            case TAG_WEEK:
                return new WeekFragment();
            case TAG_REMAINS:
                return new RemainsFragment();
            case TAG_SPLEET:
                return new SpleetFragment();
            case TAG_PROGRESS:
                return new ProgressFragment();
            case TAG_SETTINGS:
                return new SettingsFragment();
            default:
                return null;
        }
    }
}
