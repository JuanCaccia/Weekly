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
    const listJson = (await listRes.json()) as { result: { tools: Array<{ name: string }> } };
    const toolNames = listJson.result.tools.map((t) => t.name).sort();
    expect(toolNames).toEqual([
      "create_tasks",
      "delete_task",
      "find_free_slots",
      "get_remains",
      "get_week_schedule",
      "list_spleets",
      "move_or_update_task",
      "project_spleet",
    ]);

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

    // 4. get_week_schedule via MCP
    const weekRes = await handleWorkerRequest(
      mcpRequest({
        jsonrpc: "2.0",
        id: 4,
        method: "tools/call",
        params: {
          name: "get_week_schedule",
          arguments: { week_start_date: "2027-01-06" },
        },
      }),
      container
    );
    const weekJson = (await weekRes.json()) as {
      result: { content: Array<{ text: string }> };
    };
    const weekData = JSON.parse(weekJson.result.content[0].text) as {
      weekStart: string;
      days: Array<{ date: string; tasks: Array<{ syncId: string }> }>;
    };
    expect(weekData.weekStart).toBe("2027-01-04");
    expect(weekData.days[0].tasks[0].syncId).toBe(createdId);

    // 5. delete_task via MCP
    const deleteRes = await handleWorkerRequest(
      mcpRequest({
        jsonrpc: "2.0",
        id: 5,
        method: "tools/call",
        params: {
          name: "delete_task",
          arguments: { sync_id: createdId },
        },
      }),
      container
    );
    const deleteJson = (await deleteRes.json()) as {
      result: { content: Array<{ text: string }> };
    };
    expect(JSON.parse(deleteJson.result.content[0].text).deleted).toBe(true);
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
