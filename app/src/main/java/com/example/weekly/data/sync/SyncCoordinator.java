package com.example.weekly.data.sync;

import android.util.Log;

import com.example.weekly.data.local.AppDatabase;
import com.example.weekly.data.local.dao.SpleetHeaderDao;
import com.example.weekly.data.local.dao.SpleetTaskDao;
import com.example.weekly.data.local.dao.TaskDao;
import com.example.weekly.data.local.dao.TaskReminderDao;
import com.example.weekly.data.local.entities.SpleetHeaderEntity;
import com.example.weekly.data.local.entities.SpleetTaskEntity;
import com.example.weekly.data.local.entities.TaskEntity;
import com.example.weekly.data.local.entities.TaskReminderEntity;
import com.example.weekly.data.local.entities.TaskWithReminders;
import com.example.weekly.data.mappers.TaskMapper;
import com.example.weekly.domain.Task;
import com.example.weekly.domain.TaskReminder;
import com.example.weekly.domain.sync.SyncAuthProvider;
import com.example.weekly.domain.sync.SyncGateway;
import com.example.weekly.domain.sync.SyncModels;
import com.example.weekly.utils.SettingsManager;
import com.example.weekly.utils.TaskAlarmScheduler;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

import javax.inject.Inject;
import javax.inject.Singleton;

/**
 * Orquestador de sincronización bidireccional (Room <-> Cloudflare Worker / Neon).
 * Aplica resolución Last-Write-Wins (LWW) y reprograma alarmas locales para los cambios entrantes.
 */
@Singleton
public class SyncCoordinator {

    private static final String TAG = "SyncCoordinator";
    private static final long RESUME_COOLDOWN_MS = 30_000L;

    private final AppDatabase database;
    private final TaskDao taskDao;
    private final TaskReminderDao reminderDao;
    private final SpleetHeaderDao spleetHeaderDao;
    private final SpleetTaskDao spleetTaskDao;
    private final SyncAuthProvider authProvider;
    private final SyncGateway syncGateway;
    private final SettingsManager settingsManager;
    private final TaskAlarmScheduler alarmScheduler;
    private final ExecutorService ioExecutor;

    private volatile long lastAttemptMillis = 0L;

    @Inject
    public SyncCoordinator(
            AppDatabase database,
            TaskDao taskDao,
            TaskReminderDao reminderDao,
            SpleetHeaderDao spleetHeaderDao,
            SpleetTaskDao spleetTaskDao,
            SyncAuthProvider authProvider,
            SyncGateway syncGateway,
            SettingsManager settingsManager,
            TaskAlarmScheduler alarmScheduler,
            ExecutorService ioExecutor
    ) {
        this.database = database;
        this.taskDao = taskDao;
        this.reminderDao = reminderDao;
        this.spleetHeaderDao = spleetHeaderDao;
        this.spleetTaskDao = spleetTaskDao;
        this.authProvider = authProvider;
        this.syncGateway = syncGateway;
        this.settingsManager = settingsManager;
        this.alarmScheduler = alarmScheduler;
        this.ioExecutor = ioExecutor;
    }

    /**
     * Lanza una sincronización en segundo plano si está habilitada y configurada.
     */
    public void syncAsync(boolean respectCooldown, Consumer<SyncModels.SyncOutcome> callback) {
        if (!authProvider.isSyncEnabled() || !authProvider.isConfigured()) {
            if (callback != null) {
                callback.accept(SyncModels.SyncOutcome.skipped("Sync desactivado o no configurado"));
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (respectCooldown && (now - lastAttemptMillis) < RESUME_COOLDOWN_MS) {
            if (callback != null) {
                callback.accept(SyncModels.SyncOutcome.skipped("Cooldown activo"));
            }
            return;
        }
        ioExecutor.execute(() -> {
            SyncModels.SyncOutcome outcome = syncNow();
            if (callback != null) {
                callback.accept(outcome);
            }
        });
    }

    /**
     * Ejecuta un ciclo completo de sincronización (backfill -> push dirty -> pull -> apply LWW).
     * Debe invocarse desde un hilo de background (WorkManager o ioExecutor).
     */
    public synchronized SyncModels.SyncOutcome syncNow() {
        if (!authProvider.isSyncEnabled()) {
            return SyncModels.SyncOutcome.skipped("Sincronización desactivada");
        }
        if (!authProvider.isConfigured()) {
            return SyncModels.SyncOutcome.failure("Falta configurar la URL del Worker o el Token");
        }

        lastAttemptMillis = System.currentTimeMillis();

        try {
            // 1. Backfill de UUIDs para filas migradas desde Room v17
            backfillMissingSyncIds();

            // 2. Recolectar cambios locales pendientes (dirty = 1)
            SyncModels.SyncRequest request = buildSyncRequest();
            int pushedCount = request.changes.tasks.size()
                    + request.changes.spleetHeaders.size()
                    + request.changes.spleetTasks.size();

            // 3. Llamar a POST /api/v1/sync
            SyncModels.SyncResponse response = syncGateway.sync(request);

            // 4. Aplicar cambios remotos con LWW y limpiar flags dirty en una sola transacción
            List<Task> tasksToSchedule = new ArrayList<>();
            List<Task> tasksToCancel = new ArrayList<>();
            int pulledCount = applyRemoteResponse(request, response, tasksToSchedule, tasksToCancel);

            // 5. Actualizar alarmas locales fuera de la transacción de Room
            for (Task cancelled : tasksToCancel) {
                alarmScheduler.cancelAlarm(cancelled);
            }
            for (Task scheduled : tasksToSchedule) {
                alarmScheduler.scheduleTaskAlarm(scheduled);
            }

            settingsManager.setLastSyncAt(response.serverTime);
            settingsManager.setLastSyncStatus("OK");

            Log.d(TAG, "Sync OK — pushed=" + pushedCount + ", pulled=" + pulledCount);
            return SyncModels.SyncOutcome.success(pushedCount, pulledCount, response.serverTime);
        } catch (Exception e) {
            String message = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            settingsManager.setLastSyncStatus("Error: " + message);
            Log.e(TAG, "Sync falló: " + message, e);
            return SyncModels.SyncOutcome.failure(message);
        }
    }

    private void backfillMissingSyncIds() {
        long nowMs = System.currentTimeMillis();
        database.runInTransaction(() -> {
            for (SpleetHeaderEntity h : spleetHeaderDao.findWithoutSyncId()) {
                spleetHeaderDao.assignSyncId(h.id, UUID.randomUUID().toString(), nowMs);
            }
            for (SpleetTaskEntity st : spleetTaskDao.findWithoutSyncId()) {
                spleetTaskDao.assignSyncId(st.id, UUID.randomUUID().toString(), nowMs);
            }
            for (TaskEntity t : taskDao.findWithoutSyncId()) {
                taskDao.assignSyncId(t.id, UUID.randomUUID().toString(), nowMs);
            }
        });
    }

    private SyncModels.SyncRequest buildSyncRequest() {
        SyncModels.SyncRequest request = new SyncModels.SyncRequest();
        request.since = settingsManager.getLastSyncAt();

        // Mapear headerId local -> headerSyncId para los SpleetTasks sucios
        Map<Long, String> headerSyncIdCache = new HashMap<>();

        List<SpleetHeaderEntity> dirtyHeaders = spleetHeaderDao.findDirty();
        for (SpleetHeaderEntity h : dirtyHeaders) {
            if (h.syncId == null || h.syncId.isEmpty()) continue;
            headerSyncIdCache.put(h.id, h.syncId);

            SyncModels.SyncSpleetHeaderDto dto = new SyncModels.SyncSpleetHeaderDto();
            dto.syncId = h.syncId;
            dto.name = h.name;
            dto.updatedAt = h.updatedAt;
            dto.deletedAt = h.deletedAt;
            request.changes.spleetHeaders.add(dto);
        }

        List<SpleetTaskEntity> dirtySpleetTasks = spleetTaskDao.findDirty();
        for (SpleetTaskEntity st : dirtySpleetTasks) {
            if (st.syncId == null || st.syncId.isEmpty() || st.spleetHeaderId == null) continue;
            String headerSyncId = headerSyncIdCache.get(st.spleetHeaderId);
            if (headerSyncId == null) {
                SpleetHeaderEntity parent = spleetHeaderDao.findByIdIncludingDeleted(st.spleetHeaderId);
                if (parent == null || parent.syncId == null) continue;
                headerSyncId = parent.syncId;
                headerSyncIdCache.put(st.spleetHeaderId, headerSyncId);
            }

            SyncModels.SyncSpleetTaskDto dto = new SyncModels.SyncSpleetTaskDto();
            dto.syncId = st.syncId;
            dto.headerSyncId = headerSyncId;
            dto.title = st.title;
            dto.priority = st.priority;
            dto.hasTimeBlock = st.hasTimeBlock;
            dto.startTime = st.startTime;
            dto.endTime = st.endTime;
            dto.dayOfWeek = st.dayOfWeek != null ? st.dayOfWeek : 1;
            dto.isEvent = st.isEvent;
            dto.isImportant = st.isImportant;
            dto.updatedAt = st.updatedAt;
            dto.deletedAt = st.deletedAt;
            request.changes.spleetTasks.add(dto);
        }

        List<TaskWithReminders> dirtyTasks = taskDao.findDirtyWithReminders();
        for (TaskWithReminders twr : dirtyTasks) {
            TaskEntity t = twr.task;
            if (t == null || t.syncId == null || t.syncId.isEmpty()) continue;

            SyncModels.SyncTaskDto dto = new SyncModels.SyncTaskDto();
            dto.syncId = t.syncId;
            dto.title = t.title;
            dto.isCompleted = t.isCompleted;
            dto.priority = t.priority;
            dto.deadline = t.deadline;
            dto.hasTimeBlock = t.hasTimeBlock;
            dto.startTime = t.startTime;
            dto.endTime = t.endTime;
            dto.isTemplate = t.isTemplate;
            dto.dayOfWeek = t.dayOfWeek;
            dto.reprogrammedCount = t.reprogrammedCount;
            dto.hasCollision = t.hasCollision;
            dto.isEvent = t.isEvent;
            dto.isImportant = t.isImportant;
            dto.importantColor = t.importantColor;
            dto.updatedAt = t.updatedAt;
            dto.deletedAt = t.deletedAt;

            List<TaskReminder> reminders = new ArrayList<>();
            if (twr.reminders != null) {
                for (TaskReminderEntity rem : twr.reminders) {
                    reminders.add(TaskMapper.toDomainReminder(rem));
                }
            }
            dto.reminders = reminders;
            request.changes.tasks.add(dto);
        }

        return request;
    }

    private int applyRemoteResponse(
            SyncModels.SyncRequest pushed,
            SyncModels.SyncResponse response,
            List<Task> tasksToSchedule,
            List<Task> tasksToCancel
    ) {
        final int[] pulledCount = {0};

        database.runInTransaction(() -> {
            // 1. Limpiar dirty únicamente en filas que no fueron editadas durante el vuelo HTTP
            for (SyncModels.SyncTaskDto t : pushed.changes.tasks) {
                taskDao.clearDirtyIfUnchanged(t.syncId, t.updatedAt);
            }
            for (SyncModels.SyncSpleetHeaderDto h : pushed.changes.spleetHeaders) {
                spleetHeaderDao.clearDirtyIfUnchanged(h.syncId, h.updatedAt);
            }
            for (SyncModels.SyncSpleetTaskDto st : pushed.changes.spleetTasks) {
                spleetTaskDao.clearDirtyIfUnchanged(st.syncId, st.updatedAt);
            }

            if (response.changes == null) return;

            // 2. Aplicar SpleetHeaders primero (FK padre)
            if (response.changes.spleetHeaders != null) {
                for (SyncModels.SyncSpleetHeaderDto remote : response.changes.spleetHeaders) {
                    SpleetHeaderEntity local = spleetHeaderDao.findBySyncId(remote.syncId);
                    if (local != null && local.updatedAt > remote.updatedAt) {
                        continue; // El cambio local es más reciente (LWW)
                    }
                    SpleetHeaderEntity entity = local != null ? local : new SpleetHeaderEntity();
                    entity.syncId = remote.syncId;
                    entity.name = remote.name;
                    entity.updatedAt = remote.updatedAt;
                    entity.deletedAt = remote.deletedAt;
                    entity.dirty = false;

                    if (entity.id == null) {
                        spleetHeaderDao.insert(entity);
                    } else {
                        spleetHeaderDao.update(entity);
                    }
                    pulledCount[0]++;
                }
            }

            // 3. Aplicar SpleetTasks resolviendo spleetHeaderId por headerSyncId
            if (response.changes.spleetTasks != null) {
                for (SyncModels.SyncSpleetTaskDto remote : response.changes.spleetTasks) {
                    SpleetHeaderEntity parent = spleetHeaderDao.findBySyncId(remote.headerSyncId);
                    if (parent == null || parent.id == null) {
                        continue;
                    }

                    SpleetTaskEntity local = spleetTaskDao.findBySyncId(remote.syncId);
                    if (local != null && local.updatedAt > remote.updatedAt) {
                        continue;
                    }

                    SpleetTaskEntity entity = local != null ? local : new SpleetTaskEntity();
                    entity.syncId = remote.syncId;
                    entity.spleetHeaderId = parent.id;
                    entity.title = remote.title;
                    entity.priority = remote.priority;
                    entity.hasTimeBlock = remote.hasTimeBlock;
                    entity.startTime = remote.startTime;
                    entity.endTime = remote.endTime;
                    entity.dayOfWeek = remote.dayOfWeek;
                    entity.isEvent = remote.isEvent;
                    entity.isImportant = remote.isImportant;
                    entity.updatedAt = remote.updatedAt;
                    entity.deletedAt = remote.deletedAt;
                    entity.dirty = false;

                    if (entity.id == null) {
                        spleetTaskDao.insert(entity);
                    } else {
                        spleetTaskDao.update(entity);
                    }
                    pulledCount[0]++;
                }
            }

            // 4. Aplicar Tasks + Reminders
            if (response.changes.tasks != null) {
                for (SyncModels.SyncTaskDto remote : response.changes.tasks) {
                    TaskWithReminders localWithReminders = taskDao.findBySyncIdWithReminders(remote.syncId);
                    TaskEntity local = localWithReminders != null ? localWithReminders.task : null;
                    if (local != null && local.updatedAt > remote.updatedAt) {
                        continue; // El cambio local es más reciente
                    }

                    // Evitar trabajo redundante si ya tenemos exactamente la misma versión limpia
                    if (local != null && !local.dirty && local.updatedAt == remote.updatedAt) {
                        continue;
                    }

                    TaskEntity entity = local != null ? local : new TaskEntity();
                    entity.syncId = remote.syncId;
                    entity.title = remote.title;
                    entity.isCompleted = remote.isCompleted;
                    entity.priority = remote.priority;
                    entity.deadline = remote.deadline;
                    entity.hasTimeBlock = remote.hasTimeBlock;
                    entity.startTime = remote.startTime;
                    entity.endTime = remote.endTime;
                    entity.isTemplate = remote.isTemplate;
                    entity.dayOfWeek = remote.dayOfWeek;
                    entity.reprogrammedCount = remote.reprogrammedCount;
                    entity.hasCollision = remote.hasCollision;
                    entity.isEvent = remote.isEvent;
                    entity.isImportant = remote.isImportant;
                    entity.importantColor = remote.importantColor;
                    entity.updatedAt = remote.updatedAt;
                    entity.deletedAt = remote.deletedAt;
                    entity.dirty = false;

                    long localId;
                    if (entity.id == null) {
                        localId = taskDao.insertTask(entity);
                        entity.id = localId;
                    } else {
                        taskDao.updateTask(entity);
                        localId = entity.id;
                    }

                    reminderDao.deleteByTaskId(localId);
                    List<TaskReminderEntity> reminderEntities = new ArrayList<>();
                    if (remote.deletedAt == null && remote.reminders != null && !remote.reminders.isEmpty()) {
                        for (TaskReminder r : remote.reminders) {
                            TaskReminderEntity remEntity = TaskMapper.toEntityReminder(r);
                            remEntity.id = null;
                            remEntity.taskId = localId;
                            reminderEntities.add(remEntity);
                        }
                        reminderDao.insertAll(reminderEntities);
                    }

                    Task domainTask = TaskMapper.toDomain(entity, reminderEntities);
                    if (remote.deletedAt != null || remote.isCompleted) {
                        tasksToCancel.add(domainTask);
                    } else if (!remote.isTemplate) {
                        tasksToSchedule.add(domainTask);
                    }

                    pulledCount[0]++;
                }
            }
        });

        return pulledCount[0];
    }
}
