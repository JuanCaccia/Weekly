package com.example.weekly.domain.sync;

import com.example.weekly.domain.TaskReminder;

import java.util.ArrayList;
import java.util.List;

/**
 * DTOs puros de Java para el protocolo incremental de sincronización (POST /api/v1/sync).
 */
public final class SyncModels {

    private SyncModels() {}

    public static class SyncTaskDto {
        public String syncId;
        public String title;
        public boolean isCompleted;
        public String priority; // "HIGH", "MEDIUM", "LOW", or null
        public String deadline; // ISO LocalDateTime YYYY-MM-DDTHH:mm:ss
        public boolean hasTimeBlock;
        public String startTime; // HH:mm or HH:mm:ss
        public String endTime;   // HH:mm or HH:mm:ss
        public boolean isTemplate;
        public Integer dayOfWeek;
        public int reprogrammedCount;
        public boolean hasCollision;
        public boolean isEvent;
        public boolean isImportant;
        public String importantColor;
        public List<TaskReminder> reminders = new ArrayList<>();
        public long updatedAt;
        public Long deletedAt;
    }

    public static class SyncSpleetHeaderDto {
        public String syncId;
        public String name;
        public long updatedAt;
        public Long deletedAt;
    }

    public static class SyncSpleetTaskDto {
        public String syncId;
        public String headerSyncId;
        public String title;
        public String priority;
        public boolean hasTimeBlock;
        public String startTime;
        public String endTime;
        public int dayOfWeek;
        public boolean isEvent;
        public boolean isImportant;
        public long updatedAt;
        public Long deletedAt;
    }

    public static class SyncChanges {
        public List<SyncTaskDto> tasks = new ArrayList<>();
        public List<SyncSpleetHeaderDto> spleetHeaders = new ArrayList<>();
        public List<SyncSpleetTaskDto> spleetTasks = new ArrayList<>();
    }

    public static class SyncRequest {
        public long since;
        public SyncChanges changes = new SyncChanges();
    }

    public static class SyncResponse {
        public long serverTime;
        public SyncChanges changes = new SyncChanges();
    }

    public static class SyncOutcome {
        public final boolean success;
        public final boolean skipped;
        public final int pushedCount;
        public final int pulledCount;
        public final long serverTime;
        public final String message;

        private SyncOutcome(boolean success, boolean skipped, int pushedCount, int pulledCount, long serverTime, String message) {
            this.success = success;
            this.skipped = skipped;
            this.pushedCount = pushedCount;
            this.pulledCount = pulledCount;
            this.serverTime = serverTime;
            this.message = message;
        }

        public static SyncOutcome skipped(String reason) {
            return new SyncOutcome(true, true, 0, 0, 0L, reason);
        }

        public static SyncOutcome success(int pushedCount, int pulledCount, long serverTime) {
            return new SyncOutcome(true, false, pushedCount, pulledCount, serverTime, "Sincronización completada");
        }

        public static SyncOutcome failure(String errorMessage) {
            return new SyncOutcome(false, false, 0, 0, 0L, errorMessage);
        }
    }
}
