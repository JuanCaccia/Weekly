import { describe, expect, it } from "vitest";
import { SingleUserTokenAuth } from "../src/adapters/auth/singleUserTokenAuth.js";
import { WeeklyService } from "../src/application/weeklyService.js";
import type { AppContainer } from "../src/container.js";
import { handleWorkerRequest } from "../src/index.js";
import { InMemoryWeeklyStore } from "./inMemoryWeeklyStore.js";

const TEST_TOKEN = "super-secret-weekly-token";

function createTestContainer(nowMs = 1_700_000_000_000): {
  container: AppContainer;
  store: InMemoryWeeklyStore;
} {
  const store = new InMemoryWeeklyStore();
  let seq = 1;
  const service = new WeeklyService(
    store,
    () => nowMs,
    () => `uuid-${seq++}`
  );
  const auth = new SingleUserTokenAuth(TEST_TOKEN, "owner");
  return { container: { auth, store, service }, store };
}

function mcpRequest(body: unknown, token: string | null = TEST_TOKEN): Request {
  const headers: Record<string, string> = {
    "Content-Type": "application/json",
    Accept: "application/json, text/event-stream",
  };
  if (token !== null) {
    headers.Authorization = `Bearer ${token}`;
  }
  return new Request("https://weekly.example.workers.dev/mcp", {
    method: "POST",
    headers,
    body: JSON.stringify(body),
  });
}

describe("HTTP Sync API & MCP Worker", () => {
  it("responds to GET /health without auth", async () => {
    const { container } = createTestContainer();
    const res = await handleWorkerRequest(
      new Request("https://weekly.example.workers.dev/health"),
      container
    );
    expect(res.status).toBe(200);
    const body = (await res.json()) as { status: string; service: string };
    expect(body.status).toBe("ok");
    expect(body.service).toBe("weekly-sync-mcp");
  });

  it("rejects unauthenticated requests on /api/v1/sync and /mcp", async () => {
    const { container } = createTestContainer();

    const syncRes = await handleWorkerRequest(
      new Request("https://weekly.example.workers.dev/api/v1/sync", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ since: 0, changes: { tasks: [], spleetHeaders: [], spleetTasks: [] } }),
      }),
      container
    );
    expect(syncRes.status).toBe(401);

    const mcpRes = await handleWorkerRequest(
      mcpRequest({ jsonrpc: "2.0", id: 1, method: "tools/list" }, "wrong-token"),
      container
    );
    expect(mcpRes.status).toBe(401);
  });

  it("supports push + pull round-trip via POST /api/v1/sync", async () => {
    const { container } = createTestContainer(5000);

    const pushRes = await handleWorkerRequest(
      new Request("https://weekly.example.workers.dev/api/v1/sync", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${TEST_TOKEN}`,
        },
        body: JSON.stringify({
          since: 0,
          changes: {
            tasks: [
              {
                syncId: "android-task-1",
                title: "Gimnasio",
                isCompleted: false,
                priority: "HIGH",
                deadline: "2027-01-04T08:00:00",
                hasTimeBlock: true,
                startTime: "08:00",
                endTime: "09:30",
                isTemplate: false,
                dayOfWeek: 1,
                reprogrammedCount: 0,
                hasCollision: false,
                isEvent: false,
                isImportant: false,
                importantColor: null,
                reminders: [{ minutesBefore: 15, dayOfWeek: null, specificTime: null, specificDate: null }],
                updatedAt: 4000,
                deletedAt: null,
              },
            ],
            spleetHeaders: [],
            spleetTasks: [],
          },
        }),
      }),
      container
    );

    expect(pushRes.status).toBe(200);
    const data = (await pushRes.json()) as {
      serverTime: number;
      changes: { tasks: Array<{ syncId: string; title: string }> };
    };
    expect(data.serverTime).toBe(5000);
    expect(data.changes.tasks).toHaveLength(1);
    expect(data.changes.tasks[0].title).toBe("Gimnasio");
  });

  it("handles MCP initialize, tools/list, and tools/call end-to-end", async () => {
    const { container } = createTestContainer(10_000);

    // 1. Initialize
    const initRes = await handleWorkerRequest(
      mcpRequest({
        jsonrpc: "2.0",
        id: 1,
        method: "initialize",
        params: {
          protocolVersion: "2025-03-26",
          capabilities: {},
          clientInfo: { name: "vitest-client", version: "1.0.0" },
        },
      }),
      container
    );
    expect(initRes.status).toBe(200);
    const initJson = (await initRes.json()) as { result: { serverInfo: { name: string } } };
    expect(initJson.result.serverInfo.name).toBe("weekly-mcp");

    // 2. tools/list
    const listRes = await handleWorkerRequest(
      mcpRequest({
        jsonrpc: "2.0",
        id: 2,
        method: "tools/list",
        params: {},
      }),
      container
    );
    expect(listRes.status).toBe(200);
    const listJson = (await listRes.json()) as {
      result: { tools: Array<{ name: string; annotations?: { readOnlyHint?: boolean; destructiveHint?: boolean } }> };
    };
    const toolNames = listJson.result.tools.map((t) => t.name).sort();
    expect(toolNames).toEqual([
      "batch_update_tasks",
      "create_tasks",
      "delete_task",
      "delete_tasks",
      "find_free_slots",
      "get_planning_context",
      "get_remains",
      "get_spleet_tasks",
      "get_week_schedule",
      "list_spleets",
      "move_or_update_task",
      "project_spleet",
      "save_spleet",
    ]);

    const byName = new Map(listJson.result.tools.map((t) => [t.name, t]));
    expect(byName.get("get_planning_context")?.annotations?.readOnlyHint).toBe(true);
    expect(byName.get("create_tasks")?.annotations?.destructiveHint).toBe(false);
    expect(byName.get("delete_tasks")?.annotations?.destructiveHint).toBe(true);

    // 3. create_tasks via MCP
    const createRes = await handleWorkerRequest(
      mcpRequest({
        jsonrpc: "2.0",
        id: 3,
        method: "tools/call",
        params: {
          name: "create_tasks",
          arguments: {
            tasks: [
              {
                title: "Estudiar Arquitectura Hexagonal",
                date: "2027-01-04",
                priority: "HIGH",
                hasTimeBlock: true,
                startTime: "10:00",
                endTime: "12:00",
              },
              {
                title: "Choque intencional",
                date: "2027-01-04",
                hasTimeBlock: true,
                startTime: "11:00",
                endTime: "12:30",
              },
            ],
          },
        },
      }),
      container
    );
    expect(createRes.status).toBe(200);
    const createJson = (await createRes.json()) as {
      result: { content: Array<{ text: string }> };
    };
    const createPayload = JSON.parse(createJson.result.content[0].text) as {
      created: Array<{ syncId: string; title: string }>;
      rejected: Array<{ title: string; reason: string }>;
    };
    expect(createPayload.created).toHaveLength(1);
    expect(createPayload.rejected).toHaveLength(1);
    const createdId = createPayload.created[0].syncId;

    // 4. save_spleet + get_spleet_tasks via MCP
    const saveSpleetRes = await handleWorkerRequest(
      mcpRequest({
        jsonrpc: "2.0",
        id: 4,
        method: "tools/call",
        params: {
          name: "save_spleet",
          arguments: {
            name: "Semana Base",
            tasks: [
              {
                title: "Gimnasio",
                day_of_week: 1,
                priority: "HIGH",
                has_time_block: true,
                start_time: "07:30",
                end_time: "08:30",
              },
            ],
          },
        },
      }),
      container
    );
    const saveSpleetJson = (await saveSpleetRes.json()) as {
      result: { content: Array<{ text: string }> };
    };
    const spleetPayload = JSON.parse(saveSpleetJson.result.content[0].text) as {
      header: { syncId: string };
      savedTasks: Array<{ title: string }>;
    };
    expect(spleetPayload.savedTasks).toHaveLength(1);

    const spleetTasksRes = await handleWorkerRequest(
      mcpRequest({
        jsonrpc: "2.0",
        id: 5,
        method: "tools/call",
        params: {
          name: "get_spleet_tasks",
          arguments: { header_sync_id: spleetPayload.header.syncId },
        },
      }),
      container
    );
    const spleetTasksJson = (await spleetTasksRes.json()) as {
      result: { content: Array<{ text: string }> };
    };
    expect(JSON.parse(spleetTasksJson.result.content[0].text).count).toBe(1);

    // 5. get_planning_context (1 sola llamada devuelve semana + remains + spleets)
    const ctxRes = await handleWorkerRequest(
      mcpRequest({
        jsonrpc: "2.0",
        id: 6,
        method: "tools/call",
        params: {
          name: "get_planning_context",
          arguments: { week_start_date: "2027-01-06" },
        },
      }),
      container
    );
    const ctxJson = (await ctxRes.json()) as {
      result: { content: Array<{ text: string }> };
    };
    const ctxData = JSON.parse(ctxJson.result.content[0].text) as {
      weekStart: string;
      days: Array<{ date: string; tasks: Array<{ syncId: string }> }>;
      remains: Array<{ syncId: string }>;
      spleets: Array<{ syncId: string }>;
    };
    expect(ctxData.weekStart).toBe("2027-01-04");
    expect(ctxData.days[0].tasks[0].syncId).toBe(createdId);
    expect(ctxData.remains).toHaveLength(1);
    expect(ctxData.spleets).toHaveLength(1);

    // 6. batch_update_tasks via MCP
    const batchRes = await handleWorkerRequest(
      mcpRequest({
        jsonrpc: "2.0",
        id: 7,
        method: "tools/call",
        params: {
          name: "batch_update_tasks",
          arguments: {
            updates: [{ sync_id: createdId, is_completed: true }],
          },
        },
      }),
      container
    );
    const batchJson = (await batchRes.json()) as {
      result: { content: Array<{ text: string }> };
    };
    expect(JSON.parse(batchJson.result.content[0].text).updated[0].isCompleted).toBe(true);

    // 7. delete_tasks via MCP
    const deleteRes = await handleWorkerRequest(
      mcpRequest({
        jsonrpc: "2.0",
        id: 8,
        method: "tools/call",
        params: {
          name: "delete_tasks",
          arguments: { sync_ids: [createdId, "inexistente"] },
        },
      }),
      container
    );
    const deleteJson = (await deleteRes.json()) as {
      result: { content: Array<{ text: string }> };
    };
    const deletePayload = JSON.parse(deleteJson.result.content[0].text) as {
      deletedSyncIds: string[];
      notFoundSyncIds: string[];
    };
    expect(deletePayload.deletedSyncIds).toEqual([createdId]);
    expect(deletePayload.notFoundSyncIds).toEqual(["inexistente"]);
  });

  it("returns 405 Method Not Allowed on GET /mcp (stateless mode) and 202 on notifications/initialized", async () => {
    const { container } = createTestContainer();

    const getRes = await handleWorkerRequest(
      new Request("https://weekly.example.workers.dev/mcp", {
        method: "GET",
        headers: {
          Authorization: `Bearer ${TEST_TOKEN}`,
          Accept: "text/event-stream",
        },
      }),
      container
    );
    expect(getRes.status).toBe(405);
    expect(getRes.headers.get("Allow")).toBe("POST, OPTIONS");

    const notifRes = await handleWorkerRequest(
      mcpRequest({
        jsonrpc: "2.0",
        method: "notifications/initialized",
      }),
      container
    );
    expect(notifRes.status).toBe(202);
  });
});
