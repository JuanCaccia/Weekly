package com.example.weekly.data.local.entities;

import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "spleet_headers",
        indices = {
                @Index("syncId"),
                @Index("dirty")
        }
)
public class SpleetHeaderEntity {
    @PrimaryKey(autoGenerate = true)
    public Long id;
    
    public String name;

    public String syncId;
    public long updatedAt;
    public Long deletedAt;
    public boolean dirty;

    public SpleetHeaderEntity() {}

    @Ignore
    public SpleetHeaderEntity(String name) {
        this.name = name;
    }
}
