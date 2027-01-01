package com.example.weekly.utils;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.hilt.work.HiltWorker;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.weekly.data.sync.SyncCoordinator;
import com.example.weekly.domain.sync.SyncModels;

import java.util.concurrent.TimeUnit;

import dagger.assisted.Assisted;
import dagger.assisted.AssistedInject;

/**
 * Worker de sincronización en segundo plano con WorkManager + Hilt.
 * Ejecuta sincronización periódica (15 min con red disponible) y sincronizaciones
 * puntuales agrupadas tras mutaciones locales.
 */
@HiltWorker
public class SyncWorker extends Worker {

    public static final String PERIODIC_WORK_NAME = "weekly_cloud_sync_periodic";
    public static final String IMMEDIATE_WORK_NAME = "weekly_cloud_sync_immediate";

    private final SyncCoordinator syncCoordinator;

    @AssistedInject
    public SyncWorker(
            @Assisted @NonNull Context context,
            @Assisted @NonNull WorkerParameters params,
            SyncCoordinator syncCoordinator
    ) {
        super(context, params);
        this.syncCoordinator = syncCoordinator;
    }

    @NonNull
    @Override
    public Result doWork() {
        SyncModels.SyncOutcome outcome = syncCoordinator.syncNow();
        if (outcome.success || outcome.skipped) {
            return Result.success();
        }
        return getRunAttemptCount() < 3 ? Result.retry() : Result.failure();
    }

    /**
     * Registra el trabajo periódico si la sincronización está habilitada (sin reiniciar el ciclo).
     */
    public static void scheduleIfEnabled(@NonNull Context context) {
        SettingsManager settings = new SettingsManager(context);
        if (settings.isSyncEnabled()) {
            enqueuePeriodic(context, ExistingPeriodicWorkPolicy.KEEP);
        } else {
            cancel(context);
        }
    }

    /**
     * Actualiza o cancela la programación periódica tras cambios en Ajustes.
     */
    public static void updateSchedule(@NonNull Context context) {
        SettingsManager settings = new SettingsManager(context);
        if (settings.isSyncEnabled()) {
            enqueuePeriodic(context, ExistingPeriodicWorkPolicy.UPDATE);
        } else {
            cancel(context);
        }
    }

    public static void cancel(@NonNull Context context) {
        WorkManager wm = WorkManager.getInstance(context);
        wm.cancelUniqueWork(PERIODIC_WORK_NAME);
        wm.cancelUniqueWork(IMMEDIATE_WORK_NAME);
    }

    /**
     * Encola una sincronización rápida (con debounce de 2s) si sync está habilitado.
     * Si el usuario edita offline, WorkManager ejecutará el sync automáticamente al recuperar conexión.
     */
    public static void triggerImmediateSync(@NonNull Context context) {
        SettingsManager settings = new SettingsManager(context);
        if (!settings.isSyncEnabled() || settings.getSyncBaseUrl().isEmpty() || settings.getSyncApiToken().isEmpty()) {
            return;
        }

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SyncWorker.class)
                .setInitialDelay(2, TimeUnit.SECONDS)
                .setConstraints(networkConnectedConstraints())
                .build();

        WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
        );
    }

    private static void enqueuePeriodic(@NonNull Context context, @NonNull ExistingPeriodicWorkPolicy policy) {
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                SyncWorker.class,
                15, TimeUnit.MINUTES
        )
                .setConstraints(networkConnectedConstraints())
                .build();

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                policy,
                request
        );
    }

    private static Constraints networkConnectedConstraints() {
        return new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
    }
}
