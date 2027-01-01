package com.example.weekly.data.repositories;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Transformations;

import com.example.weekly.data.local.AppDatabase;
import com.example.weekly.data.local.dao.SpleetHeaderDao;
import com.example.weekly.data.local.dao.SpleetTaskDao;
import com.example.weekly.data.local.entities.SpleetHeaderEntity;
import com.example.weekly.data.local.entities.SpleetTaskEntity;
import com.example.weekly.data.mappers.SpleetHeaderMapper;
import com.example.weekly.data.mappers.SpleetTaskMapper;
import com.example.weekly.domain.SpleetHeader;
import com.example.weekly.domain.SpleetRepository;
import com.example.weekly.domain.SpleetTask;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import javax.inject.Inject;

public class RoomSpleetRepository implements SpleetRepository {
    private final AppDatabase database;
    private final SpleetTaskDao taskDao;
    private final SpleetHeaderDao headerDao;

    @Inject
    public RoomSpleetRepository(AppDatabase database, SpleetTaskDao taskDao, SpleetHeaderDao headerDao) {
        this.database = database;
        this.taskDao = taskDao;
        this.headerDao = headerDao;
    }

    @Override
    public void save(SpleetTask task) {
        long nowMs = System.currentTimeMillis();
        if (task.syncId == null || task.syncId.isEmpty()) {
            if (task.id != null && task.id > 0) {
                String existing = taskDao.findSyncIdById(task.id);
                task.syncId = (existing != null && !existing.isEmpty())
                        ? existing
                        : UUID.randomUUID().toString();
            } else {
                task.syncId = UUID.randomUUID().toString();
            }
        }
        task.updatedAt = nowMs;
        task.deletedAt = null;

        SpleetTaskEntity entity = SpleetTaskMapper.toEntity(task);
        entity.dirty = true;
        if (entity.id == null) {
            task.id = taskDao.insert(entity);
        } else {
            taskDao.update(entity);
        }
    }

    @Override
    public void delete(SpleetTask task) {
        if (task == null || task.id == null) return;
        taskDao.softDeleteById(task.id, System.currentTimeMillis());
    }

    @Override
    public List<SpleetTask> findAll() {
        return taskDao.findAll().stream()
                .map(SpleetTaskMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public LiveData<List<SpleetTask>> findAllLive() {
        return Transformations.map(taskDao.findAllLive(), entities ->
                entities.stream()
                        .map(SpleetTaskMapper::toDomain)
                        .collect(Collectors.toList())
        );
    }

    @Override
    public List<SpleetTask> findByHeader(Long headerId) {
        return taskDao.findByHeader(headerId).stream()
                .map(SpleetTaskMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public LiveData<List<SpleetTask>> findByHeaderLive(Long headerId) {
        return Transformations.map(taskDao.findByHeaderLive(headerId), entities ->
                entities.stream()
                        .map(SpleetTaskMapper::toDomain)
                        .collect(Collectors.toList())
        );
    }

    @Override
    public void saveHeader(SpleetHeader header) {
        long nowMs = System.currentTimeMillis();
        if (header.syncId == null || header.syncId.isEmpty()) {
            if (header.id != null && header.id > 0) {
                String existing = headerDao.findSyncIdById(header.id);
                header.syncId = (existing != null && !existing.isEmpty())
                        ? existing
                        : UUID.randomUUID().toString();
            } else {
                header.syncId = UUID.randomUUID().toString();
            }
        }
        header.updatedAt = nowMs;
        header.deletedAt = null;

        SpleetHeaderEntity entity = SpleetHeaderMapper.toEntity(header);
        entity.dirty = true;
        if (entity.id == null) {
            long id = headerDao.insert(entity);
            header.id = id;
        } else {
            headerDao.update(entity);
        }
    }

    @Override
    public void deleteHeader(SpleetHeader header) {
        if (header == null || header.id == null) return;
        long nowMs = System.currentTimeMillis();
        database.runInTransaction(() -> {
            taskDao.softDeleteByHeaderId(header.id, nowMs);
            headerDao.softDeleteById(header.id, nowMs);
        });
    }

    @Override
    public List<SpleetHeader> findAllHeaders() {
        return headerDao.findAll().stream()
                .map(SpleetHeaderMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public LiveData<List<SpleetHeader>> findAllHeadersLive() {
        return Transformations.map(headerDao.findAllLive(), entities ->
                entities.stream()
                        .map(SpleetHeaderMapper::toDomain)
                        .collect(Collectors.toList())
        );
    }
}
