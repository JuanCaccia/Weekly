package com.example.weekly.ui.fragments;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.fragment.app.Fragment;

import com.example.weekly.R;
import com.example.weekly.data.sync.SyncCoordinator;
import com.example.weekly.utils.DailyBriefingWorker;
import com.example.weekly.utils.SettingsManager;
import com.example.weekly.utils.SyncWorker;
import com.example.weekly.utils.TaskAlarmScheduler;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import javax.inject.Inject;

import dagger.hilt.android.AndroidEntryPoint;

@AndroidEntryPoint
public class SettingsFragment extends Fragment {

    private static final DateTimeFormatter SYNC_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MM HH:mm", Locale.getDefault());

    @Inject
    SettingsManager settingsManager;

    @Inject
    TaskAlarmScheduler taskAlarmScheduler;

    @Inject
    SyncCoordinator syncCoordinator;

    private MaterialSwitch switchGlobalNotifications;
    private MaterialSwitch switchReminders;
    private MaterialSwitch switchImportantEvents;
    private TextView textBriefingTime;
    private TextView textCurrentTheme;

    private MaterialSwitch switchCloudSync;
    private TextView textSyncServerSummary;
    private TextView textLastSyncStatus;
    private TextView textSyncNowAction;
    private View layoutSyncServerConfig;
    private View layoutSyncNow;

    private View layoutReminders;
    private View layoutImportantEvents;
    private View layoutBriefing;
    private View layoutAppTheme;
    private View layoutSoundImportant;
    private View layoutSoundEvents;
    private View layoutSoundTasks;

    private boolean isSyncRunning = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_settings, container, false);

        switchGlobalNotifications = view.findViewById(R.id.switchGlobalNotifications);
        switchReminders = view.findViewById(R.id.switchReminders);
        switchImportantEvents = view.findViewById(R.id.switchImportantEvents);
        textBriefingTime = view.findViewById(R.id.textBriefingTime);
        textCurrentTheme = view.findViewById(R.id.textCurrentTheme);

        switchCloudSync = view.findViewById(R.id.switchCloudSync);
        textSyncServerSummary = view.findViewById(R.id.textSyncServerSummary);
        textLastSyncStatus = view.findViewById(R.id.textLastSyncStatus);
        textSyncNowAction = view.findViewById(R.id.textSyncNowAction);
        layoutSyncServerConfig = view.findViewById(R.id.layoutSyncServerConfig);
        layoutSyncNow = view.findViewById(R.id.layoutSyncNow);

        layoutReminders = view.findViewById(R.id.layoutReminders);
        layoutImportantEvents = view.findViewById(R.id.layoutImportantEvents);
        layoutBriefing = view.findViewById(R.id.layoutBriefing);
        layoutAppTheme = view.findViewById(R.id.layoutAppTheme);
        layoutSoundImportant = view.findViewById(R.id.layoutSoundImportant);
        layoutSoundEvents = view.findViewById(R.id.layoutSoundEvents);
        layoutSoundTasks = view.findViewById(R.id.layoutSoundTasks);

        setupSettings();
        setupCloudSyncSection();

        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshSyncSummaryUi();
    }

    private void setupSettings() {
        // Cargar valores iniciales
        boolean globalEnabled = settingsManager.areGlobalNotificationsEnabled();
        switchGlobalNotifications.setChecked(globalEnabled);
        switchReminders.setChecked(settingsManager.areRemindersEnabled());
        switchImportantEvents.setChecked(settingsManager.areImportantEventsEnabled());
        updateBriefingTimeText(settingsManager.getBriefingHour(), settingsManager.getBriefingMinute());
        updateThemeText(settingsManager.getAppTheme());

        updateSubSettingsVisibility(globalEnabled);

        // Listeners para guardar cambios
        switchGlobalNotifications.setOnCheckedChangeListener((buttonView, isChecked) -> {
            settingsManager.setGlobalNotificationsEnabled(isChecked);
            updateSubSettingsVisibility(isChecked);
            if (!isChecked) {
                taskAlarmScheduler.cancelAllAlarms();
            }
        });

        switchReminders.setOnCheckedChangeListener((buttonView, isChecked) -> {
            settingsManager.setRemindersEnabled(isChecked);
        });

        switchImportantEvents.setOnCheckedChangeListener((buttonView, isChecked) -> {
            settingsManager.setImportantEventsEnabled(isChecked);
        });

        textBriefingTime.setOnClickListener(v -> showTimePicker());

        layoutAppTheme.setOnClickListener(v -> showThemeSelector());

        layoutSoundImportant.setOnClickListener(v -> openChannelSettings(com.example.weekly.utils.NotificationHelper.CHANNEL_IMPORTANT));
        layoutSoundEvents.setOnClickListener(v -> openChannelSettings(com.example.weekly.utils.NotificationHelper.CHANNEL_EVENTS));
        layoutSoundTasks.setOnClickListener(v -> openChannelSettings(com.example.weekly.utils.NotificationHelper.CHANNEL_TASKS));
    }

    private void setupCloudSyncSection() {
        switchCloudSync.setChecked(settingsManager.isSyncEnabled());
        refreshSyncSummaryUi();

        switchCloudSync.setOnCheckedChangeListener((buttonView, isChecked) -> {
            settingsManager.setSyncEnabled(isChecked);
            SyncWorker.updateSchedule(requireContext());
            refreshSyncSummaryUi();

            if (isChecked && (settingsManager.getSyncBaseUrl().isEmpty() || settingsManager.getSyncApiToken().isEmpty())) {
                showSyncConfigDialog();
            } else if (isChecked) {
                runManualSync();
            }
        });

        layoutSyncServerConfig.setOnClickListener(v -> showSyncConfigDialog());
        layoutSyncNow.setOnClickListener(v -> runManualSync());
    }

    private void showSyncConfigDialog() {
        int padHorizontal = (int) (20 * getResources().getDisplayMetrics().density);
        int padTop = (int) (12 * getResources().getDisplayMetrics().density);

        LinearLayout container = new LinearLayout(requireContext());
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(padHorizontal, padTop, padHorizontal, 0);

        TextInputLayout urlLayout = new TextInputLayout(requireContext());
        urlLayout.setHint("URL del Worker (https://...workers.dev)");
        TextInputEditText urlInput = new TextInputEditText(requireContext());
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setSingleLine(true);
        urlInput.setText(settingsManager.getSyncBaseUrl());
        urlLayout.addView(urlInput);

        TextInputLayout tokenLayout = new TextInputLayout(requireContext());
        tokenLayout.setHint("Token Bearer (WEEKLY_API_TOKEN)");
        tokenLayout.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        LinearLayout.LayoutParams tokenParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        tokenParams.topMargin = padTop;
        tokenLayout.setLayoutParams(tokenParams);

        TextInputEditText tokenInput = new TextInputEditText(requireContext());
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenInput.setSingleLine(true);
        tokenInput.setText(settingsManager.getSyncApiToken());
        tokenLayout.addView(tokenInput);

        container.addView(urlLayout);
        container.addView(tokenLayout);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Configurar sincronización")
                .setView(container)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    String url = urlInput.getText() != null ? urlInput.getText().toString().trim() : "";
                    String token = tokenInput.getText() != null ? tokenInput.getText().toString().trim() : "";

                    String previousUrl = settingsManager.getSyncBaseUrl();
                    settingsManager.setSyncBaseUrl(url);
                    settingsManager.setSyncApiToken(token);
                    if (!url.equals(previousUrl)) {
                        // Si cambia el servidor, reiniciar cursor para hacer sync completo
                        settingsManager.setLastSyncAt(0L);
                    }

                    SyncWorker.updateSchedule(requireContext());
                    refreshSyncSummaryUi();

                    if (settingsManager.isSyncEnabled() && !url.isEmpty() && !token.isEmpty()) {
                        runManualSync();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void runManualSync() {
        if (isSyncRunning) return;

        if (!settingsManager.isSyncEnabled()) {
            Toast.makeText(requireContext(), "Activá la sincronización automática primero.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (settingsManager.getSyncBaseUrl().isEmpty() || settingsManager.getSyncApiToken().isEmpty()) {
            showSyncConfigDialog();
            return;
        }

        isSyncRunning = true;
        textSyncNowAction.setText("Sincronizando...");
        layoutSyncNow.setEnabled(false);

        syncCoordinator.syncAsync(false, outcome -> {
            if (!isAdded()) return;
            requireActivity().runOnUiThread(() -> {
                if (!isAdded()) return;
                isSyncRunning = false;
                layoutSyncNow.setEnabled(true);
                textSyncNowAction.setText("Sincronizar");
                refreshSyncSummaryUi();

                if (outcome.success && !outcome.skipped) {
                    String msg = String.format(
                            Locale.getDefault(),
                            "Sincronizado (%d enviados, %d recibidos)",
                            outcome.pushedCount,
                            outcome.pulledCount
                    );
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
                } else if (!outcome.success) {
                    Toast.makeText(requireContext(), "Error de sync: " + outcome.message, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void refreshSyncSummaryUi() {
        if (textSyncServerSummary == null || textLastSyncStatus == null) return;

        String url = settingsManager.getSyncBaseUrl();
        boolean hasToken = !settingsManager.getSyncApiToken().isEmpty();
        if (url.isEmpty() && !hasToken) {
            textSyncServerSummary.setText("Sin configurar");
        } else if (url.isEmpty()) {
            textSyncServerSummary.setText("Falta URL del Worker");
        } else if (!hasToken) {
            textSyncServerSummary.setText(url + " (falta token)");
        } else {
            textSyncServerSummary.setText(url);
        }

        long lastSyncAt = settingsManager.getLastSyncAt();
        String lastStatus = settingsManager.getLastSyncStatus();
        if (lastSyncAt > 0L) {
            String formatted = Instant.ofEpochMilli(lastSyncAt)
                    .atZone(ZoneId.systemDefault())
                    .format(SYNC_TIME_FORMATTER);
            if (lastStatus != null && lastStatus.startsWith("Error:")) {
                textLastSyncStatus.setText("Último: " + formatted + " • " + lastStatus);
            } else {
                textLastSyncStatus.setText("Última sincronización: " + formatted);
            }
        } else if (lastStatus != null && !lastStatus.isEmpty()) {
            textLastSyncStatus.setText(lastStatus);
        } else {
            textLastSyncStatus.setText("Nunca sincronizado");
        }

        boolean enabled = settingsManager.isSyncEnabled();
        layoutSyncNow.setAlpha(enabled ? 1.0f : 0.45f);
    }

    private void openChannelSettings(String channelId) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            Intent intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().getPackageName());
            intent.putExtra(Settings.EXTRA_CHANNEL_ID, channelId);
            startActivity(intent);
        } else {
            // En versiones anteriores a Oreo no hay canales, se abre la configuración general de notificaciones de la app
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().getPackageName());
            startActivity(intent);
        }
    }

    private void updateSubSettingsVisibility(boolean enabled) {
        float alpha = enabled ? 1.0f : 0.4f;
        layoutReminders.setAlpha(alpha);
        layoutImportantEvents.setAlpha(alpha);
        layoutBriefing.setAlpha(alpha);

        switchReminders.setEnabled(enabled);
        switchImportantEvents.setEnabled(enabled);
        textBriefingTime.setEnabled(enabled);
    }

    private void showThemeSelector() {
        String[] options = {"Claro", "Oscuro", "Predeterminado del sistema"};
        int[] modes = {
                AppCompatDelegate.MODE_NIGHT_NO,
                AppCompatDelegate.MODE_NIGHT_YES,
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        };

        int currentMode = settingsManager.getAppTheme();
        int checkedItem = 2; // Default to System
        if (currentMode == AppCompatDelegate.MODE_NIGHT_NO) checkedItem = 0;
        else if (currentMode == AppCompatDelegate.MODE_NIGHT_YES) checkedItem = 1;

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Seleccionar Tema")
                .setSingleChoiceItems(options, checkedItem, (dialog, which) -> {
                    int selectedMode = modes[which];
                    settingsManager.setAppTheme(selectedMode);
                    AppCompatDelegate.setDefaultNightMode(selectedMode);
                    updateThemeText(selectedMode);
                    dialog.dismiss();
                })
                .show();
    }

    private void updateThemeText(int mode) {
        String text = "Sistema";
        if (mode == AppCompatDelegate.MODE_NIGHT_NO) text = "Claro";
        else if (mode == AppCompatDelegate.MODE_NIGHT_YES) text = "Oscuro";
        textCurrentTheme.setText(text);
    }

    private void showTimePicker() {
        int hour = settingsManager.getBriefingHour();
        int minute = settingsManager.getBriefingMinute();

        MaterialTimePicker picker = new MaterialTimePicker.Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
                .setHour(hour)
                .setMinute(minute)
                .setTitleText("Seleccionar hora del resumen")
                .build();

        picker.addOnPositiveButtonClickListener(v -> {
            int newHour = picker.getHour();
            int newMinute = picker.getMinute();
            settingsManager.setBriefingTime(newHour, newMinute);
            updateBriefingTimeText(newHour, newMinute);
            // Reprogramar el Worker con la nueva hora
            DailyBriefingWorker.schedule(requireContext());
        });

        picker.show(getChildFragmentManager(), "daily_briefing_time_picker");
    }

    private void updateBriefingTimeText(int hour, int minute) {
        String amPm = hour >= 12 ? "PM" : "AM";
        int displayHour = hour > 12 ? hour - 12 : (hour == 0 ? 12 : hour);
        textBriefingTime.setText(String.format(Locale.getDefault(), "%02d:%02d %s", displayHour, minute, amPm));
    }
}
