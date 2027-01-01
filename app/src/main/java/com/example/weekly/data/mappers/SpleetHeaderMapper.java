package com.example.weekly.data.mappers;

import com.example.weekly.data.local.entities.SpleetHeaderEntity;
import com.example.weekly.domain.SpleetHeader;

public class SpleetHeaderMapper {
    public static SpleetHeaderEntity toEntity(SpleetHeader domain) {
        if (domain == null) return null;
        SpleetHeaderEntity entity = new SpleetHeaderEntity();
        entity.id = domain.id;
        entity.name = domain.name;
        entity.syncId = domain.syncId;
        entity.updatedAt = domain.updatedAt;
        entity.deletedAt = domain.deletedAt;
        return entity;
    }

    public static SpleetHeader toDomain(SpleetHeaderEntity entity) {
        if (entity == null) return null;
        SpleetHeader header = new SpleetHeader(entity.id, entity.name);
        header.syncId = entity.syncId;
        header.updatedAt = entity.updatedAt;
        header.deletedAt = entity.deletedAt;
        return header;
    }
}
