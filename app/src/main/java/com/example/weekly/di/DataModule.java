package com.example.weekly.di;

import android.content.Context;

import androidx.room.Room;

import com.example.weekly.data.local.AppDatabase;
import com.example.weekly.data.local.dao.SpleetHeaderDao;
import com.example.weekly.data.local.dao.SpleetTaskDao;
import com.example.weekly.data.local.dao.TaskDao;
import com.example.weekly.data.local.dao.TaskReminderDao;
import com.example.weekly.data.repositories.RoomSpleetRepository;
import com.example.weekly.data.repositories.RoomTaskRepository;
import com.example.weekly.data.sync.HttpSyncGateway;
import com.example.weekly.data.sync.SettingsSyncAuthProvider;
import com.example.weekly.domain.HeatmapService;
import com.example.weekly.domain.SpleetEngine;
import com.example.weekly.domain.SpleetRepository;
import com.example.weekly.domain.TaskRepository;
import com.example.weekly.domain.sync.SyncAuthProvider;
import com.example.weekly.domain.sync.SyncGateway;
import com.example.weekly.utils.SettingsManager;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.inject.Singleton;

import dagger.Module;
import dagger.Provides;
import dagger.hilt.InstallIn;
import dagger.hilt.android.qualifiers.ApplicationContext;
import dagger.hilt.components.SingletonComponent;
import okhttp3.OkHttpClient;

@Module
@InstallIn(SingletonComponent.class)
public class DataModule {

    @Provides
    @Singleton
    public static ExecutorService provideIoExecutor() {
        return Executors.newFixedThreadPool(2);
    }

    @Provides
    @Singleton
    public static AppDatabase provideDatabase(@ApplicationContext Context context) {
        return Room.databaseBuilder(
                context,
                AppDatabase.class,
                "weekly_db"
        )
        .addMigrations(AppDatabase.MIGRATION_16_17, AppDatabase.MIGRATION_17_18)
        .build();
    }

    @Provides
    public static TaskDao provideTaskDao(AppDatabase database) {
        return database.taskDao();
    }

    @Provides
    public static TaskReminderDao provideTaskReminderDao(AppDatabase database) {
        return database.taskReminderDao();
    }

    @Provides
    public static SpleetTaskDao provideSpleetTaskDao(AppDatabase database) {
        return database.spleetTaskDao();
    }

    @Provides
    public static SpleetHeaderDao provideSpleetHeaderDao(AppDatabase database) {
        return database.spleetHeaderDao();
    }

    @Provides
    @Singleton
    public static TaskRepository provideTaskRepository(
            AppDatabase database,
            TaskDao taskDao,
            TaskReminderDao taskReminderDao
    ) {
        return new RoomTaskRepository(database, taskDao, taskReminderDao);
    }

    @Provides
    @Singleton
    public static SpleetRepository provideSpleetRepository(
            AppDatabase database,
            SpleetTaskDao spleetTaskDao,
            SpleetHeaderDao spleetHeaderDao
    ) {
        return new RoomSpleetRepository(database, spleetTaskDao, spleetHeaderDao);
    }

    @Provides
    @Singleton
    public static OkHttpClient provideOkHttpClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .build();
    }

    /**
     * Puerto Hot-Swap de autenticación Cloud Sync.
     * Hoy: token personal en SettingsManager. Mañana: OAuth/JWT sin tocar SyncCoordinator ni HttpSyncGateway.
     */
    @Provides
    @Singleton
    public static SyncAuthProvider provideSyncAuthProvider(SettingsManager settingsManager) {
        return new SettingsSyncAuthProvider(settingsManager);
    }

    @Provides
    @Singleton
    public static SyncGateway provideSyncGateway(OkHttpClient client, SyncAuthProvider authProvider) {
        return new HttpSyncGateway(client, authProvider);
    }

    @Provides
    @Singleton
    public static HeatmapService provideHeatmapService() {
        return new HeatmapService();
    }

    @Provides
    @Singleton
    public static SpleetEngine provideSpleetEngine() {
        return new SpleetEngine();
    }
}
