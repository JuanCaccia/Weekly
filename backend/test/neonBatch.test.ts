import type { NeonQueryFunction } from "@neondatabase/serverless";
import { describe, expect, it, vi } from "vitest";
import {
  deduplicateLatest,
  NeonPostgresStore,
} from "../src/adapters/outbound/neonPostgresStore.js";
import type { SpleetHeaderRecord, SpleetTaskRecord, TaskRecord } from "../src/domain/models.js";

function makeTask(i: number, updatedAt = 1000): TaskRecord {
  return {
    syncId: `task-${i}`,
    userId: "owner",
    title: `Tarea ${i}`,
    isCompleted: false,
    priority: "MEDIUM",
    deadline: "2027-01-04T09:00:00",
    hasTimeBlock: false,
    startTime: null,
    endTime: null,
    isTemplate: false,
    dayOfWeek: 1,
    reprogrammedCount: 0,
    hasCollision: false,
    isEvent: false,
    isImportant: false,
    importantColor: null,
    reminders: [],
    updatedAt,
    deletedAt: null,
  };
}

describe("NeonPostgresStore batching (Cloudflare Free Tier subrequest budget)", () => {
  it("pushes 120 tasks + headers + spleet_tasks in a single HTTP transaction subrequest", async () => {
    const executedSubrequests: number[] = [];
    const mockTxn = vi.fn((strings: TemplateStringsArray, ...params: unknown[]) => ({
      parameterizedQuery: { query: strings.join("?"), params },
    }));
    const mockSql = Object.assign(
      vi.fn(async () => []),
      {
        transaction: vi.fn(async (fn: (txn: unknown) => unknown[]) => {
          const queries = fn(mockTxn);
          executedSubrequests.push(queries.length);
          return queries.map(() => []);
        }),
      }
    ) as unknown as NeonQueryFunction<false, false>;

    const store = new NeonPostgresStore("postgresql://unused", mockSql);

    const headers: SpleetHeaderRecord[] = [
      { syncId: "h-1", userId: "owner", name: "Semana Ideal", updatedAt: 1000, deletedAt: null },
    ];
    const spleetTasks: SpleetTaskRecord[] = Array.from({ length: 30 }, (_, i) => ({
      syncId: `st-${i}`,
      userId: "owner",
      headerSyncId: "h-1",
      title: `Bloque ${i}`,
      priority: "HIGH",
      hasTimeBlock: true,
      startTime: "08:00",
      endTime: "09:00",
      dayOfWeek: (i % 7) + 1,
      isEvent: false,
      isImportant: false,
      updatedAt: 1000,
      deletedAt: null,
    }));
    const tasks: TaskRecord[] = Array.from({ length: 120 }, (_, i) => makeTask(i));

    await store.pushChanges("owner", { tasks, spleetHeaders: headers, spleetTasks });
    await store.pullChanges("owner", 0);

    // 1 subrequest para todo el push + 1 subrequest para todo el pull = 2 subrequests totales
    expect(executedSubrequests).toEqual([3, 3]);
    expect(mockSql.transaction).toHaveBeenCalledTimes(2);
  });

  it("deduplicates duplicate syncIds keeping the latest updatedAt", () => {
    const older = makeTask(1, 1000);
    const newer = { ...makeTask(1, 2000), title: "Actualizada" };
    const other = makeTask(2, 1500);

    const result = deduplicateLatest([older, newer, other]);
    expect(result).toHaveLength(2);
    expect(result.find((t) => t.syncId === "task-1")?.title).toBe("Actualizada");
  });

  it("does not throw in constructor when DATABASE_URL is missing (lazy init for /health)", async () => {
    const store = new NeonPostgresStore("");
    await expect(store.pullChanges("owner", 0)).rejects.toThrow("DATABASE_URL");
  });
});
