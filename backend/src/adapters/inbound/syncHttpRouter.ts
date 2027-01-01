import { z } from "zod";
import type { AppContainer } from "../../container.js";
import type { SyncRequest } from "../../domain/models.js";

const prioritySchema = z.enum(["HIGH", "MEDIUM", "LOW"]);

const taskReminderSchema = z.object({
  minutesBefore: z.number().int().nullable().default(null),
  dayOfWeek: z.number().int().min(1).max(7).nullable().default(null),
  specificTime: z.string().nullable().default(null),
  specificDate: z.string().nullable().default(null),
});

const taskRecordSchema = z.object({
  syncId: z.string().min(1),
  userId: z.string().optional().default(""),
  title: z.string(),
  isCompleted: z.boolean().default(false),
  priority: prioritySchema.nullable().default(null),
  deadline: z.string().nullable().default(null),
  hasTimeBlock: z.boolean().default(false),
  startTime: z.string().nullable().default(null),
  endTime: z.string().nullable().default(null),
  isTemplate: z.boolean().default(false),
  dayOfWeek: z.number().int().min(1).max(7).nullable().default(null),
  reprogrammedCount: z.number().int().min(0).default(0),
  hasCollision: z.boolean().default(false),
  isEvent: z.boolean().default(false),
  isImportant: z.boolean().default(false),
  importantColor: z.string().nullable().default(null),
  reminders: z.array(taskReminderSchema).default([]),
  updatedAt: z.number().nonnegative().default(0),
  deletedAt: z.number().nullable().default(null),
});

const spleetHeaderRecordSchema = z.object({
  syncId: z.string().min(1),
  userId: z.string().optional().default(""),
  name: z.string(),
  updatedAt: z.number().nonnegative().default(0),
  deletedAt: z.number().nullable().default(null),
});

const spleetTaskRecordSchema = z.object({
  syncId: z.string().min(1),
  userId: z.string().optional().default(""),
  headerSyncId: z.string().min(1),
  title: z.string(),
  priority: prioritySchema.nullable().default(null),
  hasTimeBlock: z.boolean().default(false),
  startTime: z.string().nullable().default(null),
  endTime: z.string().nullable().default(null),
  dayOfWeek: z.number().int().min(1).max(7),
  isEvent: z.boolean().default(false),
  isImportant: z.boolean().default(false),
  updatedAt: z.number().nonnegative().default(0),
  deletedAt: z.number().nullable().default(null),
});

const syncRequestSchema = z.object({
  since: z.number().nonnegative().default(0),
  changes: z
    .object({
      tasks: z.array(taskRecordSchema).default([]),
      spleetHeaders: z.array(spleetHeaderRecordSchema).default([]),
      spleetTasks: z.array(spleetTaskRecordSchema).default([]),
    })
    .default({ tasks: [], spleetHeaders: [], spleetTasks: [] }),
});

export function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
    },
  });
}

export async function handleHealth(): Promise<Response> {
  return jsonResponse({
    status: "ok",
    service: "weekly-sync-mcp",
    timestamp: Date.now(),
  });
}

export async function handleSyncRequest(
  request: Request,
  container: AppContainer
): Promise<Response> {
  if (request.method !== "POST") {
    return jsonResponse({ error: "Method Not Allowed. Use POST." }, 405);
  }

  const user = await container.auth.authenticate(request);
  if (!user) {
    return jsonResponse({ error: "Unauthorized" }, 401);
  }

  let rawBody: unknown;
  try {
    rawBody = await request.json();
  } catch {
    return jsonResponse({ error: "Invalid JSON body" }, 400);
  }

  const parsed = syncRequestSchema.safeParse(rawBody);
  if (!parsed.success) {
    return jsonResponse(
      {
        error: "Invalid sync payload",
        details: parsed.error.flatten(),
      },
      400
    );
  }

  const payload: SyncRequest = parsed.data;
  const result = await container.service.sync(user.userId, payload);
  return jsonResponse(result, 200);
}
