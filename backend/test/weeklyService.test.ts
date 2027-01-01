import { describe, expect, it } from "vitest";
import { SingleUserTokenAuth } from "../src/adapters/auth/singleUserTokenAuth.js";
import { WeeklyService } from "../src/application/weeklyService.js";
import { InMemoryWeeklyStore } from "./inMemoryWeeklyStore.js";

describe("WeeklyService + AuthPort", () => {
  it("authenticates valid Bearer token and rejects invalid ones", async () => {
    const auth = new SingleUserTokenAuth("super-secret-token", "juan");
    const okReq = new Request("https://weekly.test/api/v1/sync", {
      headers: { Authorization: "Bearer super-secret-token" },
    });
    const badReq = new Request("https://weekly.test/api/v1/sync", {
      headers: { Authorization: "Bearer wrong-token" },
    });

    expect(await auth.authenticate(okReq)).toEqual({ userId: "juan" });
    expect(await auth.authenticate(badReq)).toBeNull();
  });

  it("creates tasks with collision validation and computes weekly free slots", async () => {
    const store = new InMemoryWeeklyStore();
    let seq = 1;
    const service = new WeeklyService(store, () => 1_700_000_000_000, () => `id-${seq++}`);

    const res = await service.createTasks("owner", [
      {
        title: "Estudiar",
        date: "2027-01-04",
        hasTimeBlock: true,
        startTime: "09:00",
        endTime: "11:00",
        priority: "HIGH",
      },
      {
        title: "Superpuesta",
        date: "2027-01-04",
        hasTimeBlock: true,
        startTime: "10:00",
        endTime: "12:00",
      },
      {
        title: "Sin horario",
        date: "2027-01-05",
        hasTimeBlock: false,
      },
    ]);

    expect(res.created).toHaveLength(2);
    expect(res.rejected).toHaveLength(1);
    expect(res.rejected[0].title).toBe("Superpuesta");

    const week = await service.getWeekSchedule("owner", "2027-01-06");
    expect(week.weekStart).toBe("2027-01-04");
    expect(week.weekEnd).toBe("2027-01-10");
    expect(week.days[0].tasks).toHaveLength(1);
    expect(week.days[0].freeSlots.some((s) => s.startTime === "11:00")).toBe(true);
  });

  it("resolves sync conflicts using Last-Write-Wins and propagates soft deletes", async () => {
    const store = new InMemoryWeeklyStore();
    let now = 2000;
    const service = new WeeklyService(store, () => now);

    // Push inicial con updatedAt = 1000
    await service.sync("owner", {
      since: 0,
      changes: {
        tasks: [
          {
            syncId: "t-1",
            userId: "owner",
            title: "Versión inicial",
            isCompleted: false,
            priority: "MEDIUM",
            deadline: "2027-01-04T09:00:00",
            hasTimeBlock: true,
            startTime: "09:00",
            endTime: "10:00",
            isTemplate: false,
            dayOfWeek: 1,
            reprogrammedCount: 0,
            hasCollision: false,
            isEvent: false,
            isImportant: false,
            importantColor: null,
            reminders: [],
            updatedAt: 1000,
            deletedAt: null,
          },
        ],
        spleetHeaders: [],
        spleetTasks: [],
      },
    });

    // Intento de pisar con versión más vieja (updatedAt = 500) -> debe ignorarse
    await service.sync("owner", {
      since: 0,
      changes: {
        tasks: [
          {
            ...(await store.getTaskBySyncId("owner", "t-1"))!,
            title: "Vieja",
            updatedAt: 500,
          },
        ],
        spleetHeaders: [],
        spleetTasks: [],
      },
    });
    expect((await store.getTaskBySyncId("owner", "t-1"))?.title).toBe("Versión inicial");

    // Soft-delete desde MCP -> aparece en pull siguiente
    now = 3000;
    expect(await service.deleteTask("owner", "t-1")).toBe(true);
    const pull = await service.sync("owner", {
      since: 1500,
      changes: { tasks: [], spleetHeaders: [], spleetTasks: [] },
    });
    expect(pull.changes.tasks).toHaveLength(1);
    expect(pull.changes.tasks[0].deletedAt).toBe(3000);
  });

  it("projects Spleet templates skipping collisions", async () => {
    const store = new InMemoryWeeklyStore();
    let seq = 1;
    const service = new WeeklyService(store, () => 5000, () => `proj-${seq++}`);

    await store.pushChanges("owner", {
      tasks: [],
      spleetHeaders: [{ syncId: "h-1", userId: "owner", name: "Ideal", updatedAt: 100, deletedAt: null }],
      spleetTasks: [
        {
          syncId: "st-1",
          userId: "owner",
          headerSyncId: "h-1",
          title: "Gym",
          priority: "HIGH",
          hasTimeBlock: true,
          startTime: "18:00",
          endTime: "19:00",
          dayOfWeek: 1,
          isEvent: false,
          isImportant: false,
          updatedAt: 100,
          deletedAt: null,
        },
      ],
    });

    await service.createTasks("owner", [
      {
        title: "Turno médico",
        date: "2027-01-04",
        hasTimeBlock: true,
        startTime: "18:30",
        endTime: "19:30",
      },
    ]);

    const result = await service.projectSpleetToWeek("owner", "h-1", "2027-01-04");
    expect(result.savedTasks).toHaveLength(0);
    expect(result.skippedCollisions).toHaveLength(1);
  });
});
