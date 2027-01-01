package com.example.weekly.data.local.dao;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;

import com.example.weekly.data.local.entities.TaskEntity;
import com.example.weekly.data.local.entities.TaskWithReminders;

import java.util.List;

@Dao
public interface TaskDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insertTask(TaskEntity task);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    List<Long> insertTasks(List<TaskEntity> tasks);

    @Update
    void updateTask(TaskEntity task);

    @Query("SELECT syncId FROM tasks WHERE id = :id LIMIT 1")
    String findSyncIdById(Long id);

    @Transaction
    @Query("SELECT * FROM tasks WHERE id = :id AND deletedAt IS NULL")
    TaskWithReminders findByIdWithReminders(Long id);

    @Transaction
    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL")
    List<TaskWithReminders> findAllWithReminders();

    @Transaction
    @Query("SELECT * FROM tasks WHERE isTemplate = 0 AND deletedAt IS NULL ORDER BY deadline ASC, startTime ASC")
    androidx.lifecycle.LiveData<List<TaskWithReminders>> getAllTasksLive();

    @Transaction
    @Query("SELECT * FROM tasks WHERE isTemplate = 0 AND deletedAt IS NULL AND deadline >= :startDate AND deadline <= :endDate ORDER BY deadline ASC, startTime ASC")
    List<TaskWithReminders> getTasksBetweenDatesWithReminders(String startDate, String endDate);

    @Transaction
    @Query("SELECT * FROM tasks WHERE isTemplate = 0 AND deletedAt IS NULL AND deadline >= :startDate AND deadline <= :endDate ORDER BY deadline ASC, startTime ASC")
    androidx.lifecycle.LiveData<List<TaskWithReminders>> getTasksBetweenDatesLive(String startDate, String endDate);

    @Query("SELECT * FROM tasks WHERE isTemplate = 0 AND deletedAt IS NULL AND isCompleted = 0 AND isEvent = 0")
    List<TaskEntity> getPendingTasks();

    @Query("SELECT * FROM tasks WHERE isTemplate = 1 AND deletedAt IS NULL")
    List<TaskEntity> getTemplates();

    @Query("SELECT * FROM tasks WHERE isTemplate = 1 AND deletedAt IS NULL AND dayOfWeek = :weekTypeId")
    List<TaskEntity> findTemplatesByWeekType(Long weekTypeId);

    @Query("SELECT * FROM tasks WHERE isTemplate = 0 AND deletedAt IS NULL AND isCompleted = 0 AND isEvent = 0 " +
           "ORDER BY " +
           "CASE priority WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 WHEN 'LOW' THEN 3 ELSE 4 END ASC, " +
           "deadline ASC")
    List<TaskEntity> findRemains();

    @Transaction
    @Query("SELECT * FROM tasks WHERE isTemplate = 0 AND deletedAt IS NULL AND isCompleted = 0 AND isEvent = 0 " +
           "ORDER BY " +
           "CASE priority WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 WHEN 'LOW' THEN 3 ELSE 4 END ASC, " +
           "deadline ASC")
    androidx.lifecycle.LiveData<List<TaskWithReminders>> findRemainsLive();

    @Query("SELECT * FROM tasks WHERE isCompleted = 1 AND isTemplate = 0 AND deletedAt IS NULL")
    List<TaskEntity> getArchivedTasks();

    @Transaction
    @Query("SELECT * FROM tasks WHERE isCompleted = 1 AND isTemplate = 0 AND deletedAt IS NULL")
    androidx.lifecycle.LiveData<List<TaskWithReminders>> getArchivedTasksLive();

    /**
     * Marca como eliminadas (soft-delete) tareas vencidas con más de 30 días de antigüedad.
     */
    @Query("UPDATE tasks SET deletedAt = :nowMs, updatedAt = :nowMs, dirty = 1 WHERE isTemplate = 0 AND deletedAt IS NULL AND deadline < :thresholdDate")
    void softPurgeOldTasks(String thresholdDate, long nowMs);

    /**
     * Limpia físicamente tombstones antiguos ya sincronizados.
     */
    @Query("DELETE FROM tasks WHERE deletedAt IS NOT NULL AND deletedAt < :tombstoneThresholdMs AND dirty = 0")
    void hardDeleteSyncedTombstones(long tombstoneThresholdMs);

    @Query("UPDATE tasks SET deletedAt = :nowMs, updatedAt = :nowMs, dirty = 1 WHERE id = :id")
    void softDeleteById(Long id, long nowMs);

    @Query("UPDATE tasks SET deletedAt = :nowMs, updatedAt = :nowMs, dirty = 1 WHERE id IN (:ids)")
    void softDeleteByIds(List<Long> ids, long nowMs);

    // --- Consultas exclusivas del motor de sincronización ---

    @Query("SELECT * FROM tasks WHERE syncId IS NULL OR syncId = ''")
    List<TaskEntity> findWithoutSyncId();

    @Query("UPDATE tasks SET syncId = :syncId, updatedAt = CASE WHEN updatedAt = 0 THEN :nowMs ELSE updatedAt END, dirty = 1 WHERE id = :id")
    void assignSyncId(Long id, String syncId, long nowMs);

    @Transaction
    @Query("SELECT * FROM tasks WHERE dirty = 1")
    List<TaskWithReminders> findDirtyWithReminders();

    @Transaction
    @Query("SELECT * FROM tasks WHERE syncId = :syncId LIMIT 1")
    TaskWithReminders findBySyncIdWithReminders(String syncId);

    @Query("UPDATE tasks SET dirty = 0 WHERE syncId = :syncId AND updatedAt <= :pushedUpdatedAt")
    void clearDirtyIfUnchanged(String syncId, long pushedUpdatedAt);

    @Delete
    void deleteTask(TaskEntity task);

    @Query("DELETE FROM tasks WHERE id = :id")
    void deleteById(Long id);

    @Query("DELETE FROM tasks WHERE id IN (:ids)")
    void deleteByIds(List<Long> ids);

    @Query("DELETE FROM tasks")
    void deleteAll();
}
