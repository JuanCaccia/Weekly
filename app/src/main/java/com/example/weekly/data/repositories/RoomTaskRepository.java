package com.example.weekly.data.repositories;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Transformations;

import com.example.weekly.data.local.AppDatabase;
import com.example.weekly.data.local.dao.TaskDao;
import com.example.weekly.data.local.dao.TaskReminderDao;
import com.example.weekly.data.local.entities.TaskEntity;
import com.example.weekly.data.local.entities.TaskReminderEntity;
import com.example.weekly.data.local.entities.TaskWithReminders;
import com.example.weekly.data.mappers.TaskMapper;
import com.example.weekly.domain.Task;
import com.example.weekly.domain.TaskReminder;
import com.example.weekly.domain.TaskRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

public class RoomTaskRepository implements TaskRepository {
    private final AppDatabase database;
    private final TaskDao taskDao;
    private final TaskReminderDao reminderDao;
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final long TOMBSTONE_RETENTION_MS = 30L * 24 * 60 * 60 * 1000;

    public RoomTaskRepository(AppDatabase database, TaskDao taskDao, TaskReminderDao reminderDao) {
        this.database = database;
        this.taskDao = taskDao;
        this.reminderDao = reminderDao;
    }

    @Override
    public Task save(Task task) {
        normalizeTimeBlockDefaults(task);
        long nowMs = System.currentTimeMillis();

        database.runInTransaction(() -> {
            ensureSyncMetadata(task, nowMs);
            TaskEntity entity = TaskMapper.toEntity(task);
            entity.dirty = true;
            if (entity.id == null || entity.id == 0) {
                task.id = taskDao.insertTask(entity);
            } else {
                taskDao.updateTask(entity);
            }

            if (task.id != null) {
                List<TaskReminder> reminders = task.getReminders();
                saveReminders(task.id, reminders);
                if (reminders != null && !reminders.isEmpty()) {
                    task.setReminders(findRemindersByTaskId(task.id));
                }
            }
        });

        return task;
    }

    @Override
    public List<Task> saveAll(List<Task> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return Collections.emptyList();
        }

        long nowMs = System.currentTimeMillis();
        List<Task> saved = new ArrayList<>(tasks.size());
        database.runInTransaction(() -> {
            List<TaskEntity> entities = new ArrayList<>(tasks.size());
            for (Task task : tasks) {
                normalizeTimeBlockDefaults(task);
                ensureSyncMetadata(task, nowMs);
                TaskEntity entity = TaskMapper.toEntity(task);
                entity.dirty = true;
                entities.add(entity);
            }
            List<Long> ids = taskDao.insertTasks(entities);
            for (int i = 0; i < tasks.size(); i++) {
                Task task = tasks.get(i);
                task.id = ids.get(i);
                if (task.getReminders() != null && !task.getReminders().isEmpty()) {
                    saveReminders(task.id, task.getReminders());
                    task.setReminders(findRemindersByTaskId(task.id));
                }
                saved.add(task);
            }
        });
        return saved;
    }

    private void ensureSyncMetadata(Task task, long nowMs) {
        if (task.syncId == null || task.syncId.isEmpty()) {
            if (task.id != null && task.id > 0) {
                String existingSyncId = taskDao.findSyncIdById(task.id);
                task.syncId = (existingSyncId != null && !existingSyncId.isEmpty())
                        ? existingSyncId
                        : UUID.randomUUID().toString();
            } else {
                task.syncId = UUID.randomUUID().toString();
            }
        }
        task.updatedAt = nowMs;
        task.deletedAt = null;
    }

    private void normalizeTimeBlockDefaults(Task task) {
        // Lógica de Drag & Drop: Si pasa de no tener horario a tener uno, duración por defecto 60 min.
        if (task.getStartTime() != null && (task.getDuracionMinutos() == null || task.getDuracionMinutos() == 0)) {
            task.setDuracionMinutos(60);
            task.setHasTimeBlock(true);
            if (task.getEndTime() == null) {
                task.setEndTime(task.getStartTime().plusMinutes(60));
            }
        }
    }

    @Override
    public void deleteById(Long id) {
        if (id == null) return;
        taskDao.softDeleteById(id, System.currentTimeMillis());
    }

    @Override
    public void deleteAllByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        taskDao.softDeleteByIds(ids, System.currentTimeMillis());
    }

    @Override
    public Optional<Task> findById(Long id) {
        TaskWithReminders result = taskDao.findByIdWithReminders(id);
        if (result == null || result.task == null) return Optional.empty();
        return Optional.of(TaskMapper.toDomain(result.task, result.reminders));
    }

    @Override
    public List<Task> findAll() {
        return mapWithReminders(taskDao.findAllWithReminders());
    }

    @Override
    public LiveData<List<Task>> findAllLive() {
        return Transformations.map(taskDao.getAllTasksLive(), this::mapWithReminders);
    }

    @Override
    public List<Task> findByDate(LocalDate date) {
        return findTasksBetweenDates(date, date);
    }

    @Override
    public List<Task> findTasksBetweenDates(LocalDate start, LocalDate end) {
        String startStr = start.atStartOfDay().format(DATE_TIME_FORMATTER);
        String endStr = end.atTime(23, 59, 59).format(DATE_TIME_FORMATTER);
        return mapWithReminders(taskDao.getTasksBetweenDatesWithReminders(startStr, endStr));
    }

    @Override
    public LiveData<List<Task>> findTasksBetweenDatesLive(LocalDate start, LocalDate end) {
        String startStr = start.atStartOfDay().format(DATE_TIME_FORMATTER);
        String endStr = end.atTime(23, 59, 59).format(DATE_TIME_FORMATTER);
        return Transformations.map(taskDao.getTasksBetweenDatesLive(startStr, endStr), this::mapWithReminders);
    }

    private List<Task> mapWithReminders(List<TaskWithReminders> rows) {
        if (rows == null || rows.isEmpty()) {
            return new ArrayList<>();
        }
        List<Task> result = new ArrayList<>(rows.size());
        for (TaskWithReminders tr : rows) {
            result.add(TaskMapper.toDomain(tr.task, tr.reminders));
        }
        return result;
    }

    @Override
    public List<Task> findPending() {
        return taskDao.getPendingTasks().stream()
                .map(TaskMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> getTemplates() {
        return taskDao.getTemplates().stream()
                .map(TaskMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findTemplatesByWeekType(Long weekTypeId) {
        return taskDao.findTemplatesByWeekType(weekTypeId).stream()
                .map(TaskMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public LiveData<List<Task>> findRemainsLive() {
        return Transformations.map(taskDao.findRemainsLive(), this::mapWithReminders);
    }

    @Override
    public List<Task> findRemains() {
        return taskDao.findRemains().stream()
                .map(TaskMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public LiveData<List<Task>> findArchivedLive() {
        return Transformations.map(taskDao.getArchivedTasksLive(), this::mapWithReminders);
    }

    @Override
    public List<Task> findArchived() {
        return taskDao.getArchivedTasks().stream()
                .map(TaskMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public void saveReminders(Long taskId, List<TaskReminder> reminders) {
        reminderDao.deleteByTaskId(taskId);
        if (reminders != null && !reminders.isEmpty()) {
            List<TaskReminderEntity> entities = new ArrayList<>(reminders.size());
            for (TaskReminder r : reminders) {
                TaskReminderEntity entity = TaskMapper.toEntityReminder(r);
                entity.id = null; // Forzar autogeneración ya que borramos los anteriores
                entity.taskId = taskId;
                entities.add(entity);
            }
            reminderDao.insertAll(entities);
        }
    }

    @Override
    public List<TaskReminder> findRemindersByTaskId(Long taskId) {
        return reminderDao.findByTaskId(taskId).stream()
                .map(TaskMapper::toDomainReminder)
                .collect(Collectors.toList());
    }

    @Override
    public void purgeOldData() {
        long nowMs = System.currentTimeMillis();
        String thresholdDate = LocalDateTime.now().minusDays(30).format(DATE_TIME_FORMATTER);
        taskDao.softPurgeOldTasks(thresholdDate, nowMs);
        taskDao.hardDeleteSyncedTombstones(nowMs - TOMBSTONE_RETENTION_MS);
    }
}
