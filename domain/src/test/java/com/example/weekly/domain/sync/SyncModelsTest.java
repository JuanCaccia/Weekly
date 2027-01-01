package com.example.weekly.domain.sync;

import com.example.weekly.domain.Task;

import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SyncModelsTest {

    @Test
    public void taskCopyPreservesSyncMetadata() {
        Task original = new Task();
        original.id = 42L;
        original.setTitle("Reunión semanal");
        original.syncId = "sync-uuid-123";
        original.updatedAt = 1700000000000L;
        original.deletedAt = null;

        Task copy = original.copy();
        assertEquals("sync-uuid-123", copy.syncId);
        assertEquals(1700000000000L, copy.updatedAt);
        assertNull(copy.deletedAt);
    }

    @Test
    public void projectedInstanceStartsWithoutSyncId() {
        Task template = new Task();
        template.id = 7L;
        template.setTitle("Gimnasio");
        template.setHasTimeBlock(true);
        template.setStartTime(LocalTime.of(8, 0));
        template.setEndTime(LocalTime.of(9, 0));
        template.setDeadline(LocalDateTime.of(2027, 1, 1, 8, 0));
        template.syncId = "template-uuid";
        template.updatedAt = 999L;

        Task projected = template.createProjectedInstance(LocalDate.of(2027, 1, 4));
        assertNull(projected.id);
        assertNull(projected.syncId);
        assertEquals(0L, projected.updatedAt);
        assertNull(projected.deletedAt);
    }

    @Test
    public void syncOutcomeFactoriesReflectStatus() {
        SyncModels.SyncOutcome ok = SyncModels.SyncOutcome.success(2, 5, 12345L);
        assertTrue(ok.success);
        assertFalse(ok.skipped);
        assertEquals(2, ok.pushedCount);
        assertEquals(5, ok.pulledCount);
        assertEquals(12345L, ok.serverTime);

        SyncModels.SyncOutcome skipped = SyncModels.SyncOutcome.skipped("Cooldown");
        assertTrue(skipped.success);
        assertTrue(skipped.skipped);

        SyncModels.SyncOutcome failed = SyncModels.SyncOutcome.failure("HTTP 401");
        assertFalse(failed.success);
        assertFalse(failed.skipped);
        assertEquals("HTTP 401", failed.message);
    }
}
