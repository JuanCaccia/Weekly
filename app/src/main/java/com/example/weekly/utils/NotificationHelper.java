package com.example.weekly.utils;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.os.Build;
import android.provider.Settings;

public class NotificationHelper {

    public static final String CHANNEL_IMPORTANT = "CHANNEL_IMPORTANT";
    public static final String CHANNEL_EVENTS = "CHANNEL_EVENTS";
    public static final String CHANNEL_TASKS = "CHANNEL_TASKS";
    public static final String CHANNEL_DAILY_BRIEFING = "daily_briefing";

    public static void createNotificationChannels(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager == null) return;

            // Eliminar canales antiguos si existen
            manager.deleteNotificationChannel("critical_events");
            manager.deleteNotificationChannel("reminders");

            // 1. Eventos Importantes
            NotificationChannel importantChannel = new NotificationChannel(
                    CHANNEL_IMPORTANT,
                    "Eventos Importantes",
                    NotificationManager.IMPORTANCE_HIGH
            );
            importantChannel.setDescription("Sonido para eventos marcados como prioritarios.");

            // 2. Eventos Normales
            NotificationChannel eventsChannel = new NotificationChannel(
                    CHANNEL_EVENTS,
                    "Eventos Normales",
                    NotificationManager.IMPORTANCE_DEFAULT
            );

            // 3. Tareas / Recordatorios
            NotificationChannel tasksChannel = new NotificationChannel(
                    CHANNEL_TASKS,
                    "Tareas y Recordatorios",
                    NotificationManager.IMPORTANCE_HIGH
            );

            // 4. Daily Briefing
            NotificationChannel briefingChannel = new NotificationChannel(
                    CHANNEL_DAILY_BRIEFING,
                    "Resumen Diario",
                    NotificationManager.IMPORTANCE_DEFAULT
            );

            manager.createNotificationChannel(importantChannel);
            manager.createNotificationChannel(eventsChannel);
            manager.createNotificationChannel(tasksChannel);
            manager.createNotificationChannel(briefingChannel);
        }
    }
}
