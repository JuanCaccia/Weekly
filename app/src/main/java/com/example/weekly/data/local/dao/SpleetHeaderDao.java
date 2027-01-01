package com.example.weekly.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.example.weekly.data.local.entities.SpleetHeaderEntity;

import java.util.List;

@Dao
public interface SpleetHeaderDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(SpleetHeaderEntity header);

    @Update
    void update(SpleetHeaderEntity header);

    @Delete
    void delete(SpleetHeaderEntity header);

    @Query("SELECT syncId FROM spleet_headers WHERE id = :id LIMIT 1")
    String findSyncIdById(Long id);

    @Query("SELECT * FROM spleet_headers WHERE id = :id AND deletedAt IS NULL")
    SpleetHeaderEntity findById(Long id);

    @Query("SELECT * FROM spleet_headers WHERE id = :id LIMIT 1")
    SpleetHeaderEntity findByIdIncludingDeleted(Long id);

    @Query("SELECT * FROM spleet_headers WHERE deletedAt IS NULL ORDER BY name ASC")
    List<SpleetHeaderEntity> findAll();

    @Query("SELECT * FROM spleet_headers WHERE deletedAt IS NULL ORDER BY name ASC")
    LiveData<List<SpleetHeaderEntity>> findAllLive();

    @Query("UPDATE spleet_headers SET deletedAt = :nowMs, updatedAt = :nowMs, dirty = 1 WHERE id = :id")
    void softDeleteById(Long id, long nowMs);

    // --- Consultas exclusivas del motor de sincronización ---

    @Query("SELECT * FROM spleet_headers WHERE syncId IS NULL OR syncId = ''")
    List<SpleetHeaderEntity> findWithoutSyncId();

    @Query("UPDATE spleet_headers SET syncId = :syncId, updatedAt = CASE WHEN updatedAt = 0 THEN :nowMs ELSE updatedAt END, dirty = 1 WHERE id = :id")
    void assignSyncId(Long id, String syncId, long nowMs);

    @Query("SELECT * FROM spleet_headers WHERE dirty = 1")
    List<SpleetHeaderEntity> findDirty();

    @Query("SELECT * FROM spleet_headers WHERE syncId = :syncId LIMIT 1")
    SpleetHeaderEntity findBySyncId(String syncId);

    @Query("UPDATE spleet_headers SET dirty = 0 WHERE syncId = :syncId AND updatedAt <= :pushedUpdatedAt")
    void clearDirtyIfUnchanged(String syncId, long pushedUpdatedAt);
}
