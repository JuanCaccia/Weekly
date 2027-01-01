package com.example.weekly.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.example.weekly.data.local.entities.SpleetTaskEntity;

import java.util.List;

@Dao
public interface SpleetTaskDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(SpleetTaskEntity task);

    @Update
    void update(SpleetTaskEntity task);

    @Delete
    void delete(SpleetTaskEntity task);

    @Query("SELECT syncId FROM spleet_tasks WHERE id = :id LIMIT 1")
    String findSyncIdById(Long id);

    @Query("SELECT * FROM spleet_tasks WHERE id = :id AND deletedAt IS NULL")
    SpleetTaskEntity findById(Long id);

    @Query("SELECT * FROM spleet_tasks WHERE deletedAt IS NULL ORDER BY dayOfWeek ASC, startTime ASC")
    List<SpleetTaskEntity> findAll();

    @Query("SELECT * FROM spleet_tasks WHERE deletedAt IS NULL ORDER BY dayOfWeek ASC, startTime ASC")
    LiveData<List<SpleetTaskEntity>> findAllLive();

    @Query("SELECT * FROM spleet_tasks WHERE deletedAt IS NULL AND dayOfWeek = :day ORDER BY startTime ASC")
    List<SpleetTaskEntity> findByDay(int day);

    @Query("SELECT * FROM spleet_tasks WHERE deletedAt IS NULL AND spleetHeaderId = :headerId ORDER BY dayOfWeek ASC, startTime ASC")
    List<SpleetTaskEntity> findByHeader(Long headerId);

    @Query("SELECT * FROM spleet_tasks WHERE deletedAt IS NULL AND spleetHeaderId = :headerId ORDER BY dayOfWeek ASC, startTime ASC")
    LiveData<List<SpleetTaskEntity>> findByHeaderLive(Long headerId);

    @Query("UPDATE spleet_tasks SET deletedAt = :nowMs, updatedAt = :nowMs, dirty = 1 WHERE id = :id")
    void softDeleteById(Long id, long nowMs);

    @Query("UPDATE spleet_tasks SET deletedAt = :nowMs, updatedAt = :nowMs, dirty = 1 WHERE spleetHeaderId = :headerId AND deletedAt IS NULL")
    void softDeleteByHeaderId(Long headerId, long nowMs);

    // --- Consultas exclusivas del motor de sincronización ---

    @Query("SELECT * FROM spleet_tasks WHERE syncId IS NULL OR syncId = ''")
    List<SpleetTaskEntity> findWithoutSyncId();

    @Query("UPDATE spleet_tasks SET syncId = :syncId, updatedAt = CASE WHEN updatedAt = 0 THEN :nowMs ELSE updatedAt END, dirty = 1 WHERE id = :id")
    void assignSyncId(Long id, String syncId, long nowMs);

    @Query("SELECT * FROM spleet_tasks WHERE dirty = 1")
    List<SpleetTaskEntity> findDirty();

    @Query("SELECT * FROM spleet_tasks WHERE syncId = :syncId LIMIT 1")
    SpleetTaskEntity findBySyncId(String syncId);

    @Query("UPDATE spleet_tasks SET dirty = 0 WHERE syncId = :syncId AND updatedAt <= :pushedUpdatedAt")
    void clearDirtyIfUnchanged(String syncId, long pushedUpdatedAt);
}
