import {
  neon,
  type NeonQueryFunction,
  type NeonQueryFunctionInTransaction,
  type NeonQueryInTransaction,
} from "@neondatabase/serverless";
import type {
  Priority,
  SpleetHeaderRecord,
  SpleetTaskRecord,
  SyncChanges,
  TaskRecord,
  TaskReminder,
} from "../../domain/models.js";
import type { WeeklyStorePort } from "../../ports/weeklyStorePort.js";

type Row = Record<string, unknown>;
type SqlClient = NeonQueryFunction<false, false>;
type SqlTxn = NeonQueryFunctionInTransaction<false, false>;

/**
 * Adaptador de salida sobre Neon PostgreSQL usando el driver serverless sobre HTTP.
 *
 * Optimizado para el límite de 50 subrequests del plan gratuito de Cloudflare Workers:
 * - `pushChanges()` agrupa TODOS los headers, spleet_tasks y tasks en UNA SOLA transacción HTTP
 *   usando `jsonb_to_recordset` (1 subrequest incluso al sincronizar cientos de tareas).
 * - `pullChanges()` consulta las 3 tablas en UNA SOLA transacción de lectura (1 subrequest).
 * - Inicialización lazy de `neon()` para que `/health` nunca falle con Error 1101 si falta el secret.
 */
export class NeonPostgresStore implements WeeklyStorePort {
  private sqlClient: SqlClient | null;
  private readonly databaseUrl: string;

  constructor(databaseUrl: string, sqlClientOverride?: SqlClient) {
    this.databaseUrl = (databaseUrl ?? "").trim();
    this.sqlClient = sqlClientOverride ?? null;
  }

  private getSql(): SqlClient {
    if (!this.sqlClient) {
      if (!this.databaseUrl) {
        throw new Error("DATABASE_URL secret is not configured in Cloudflare Workers.");
      }
      this.sqlClient = neon(this.databaseUrl);
    }
    return this.sqlClient;
  }

  async pullChanges(userId: string, sinceMs: number): Promise<SyncChanges> {
    const sql = this.getSql();
    const [taskRows, headerRows, spleetTaskRows] = await sql.transaction(
      (txn) => [
        txn`
          SELECT * FROM tasks
          WHERE user_id = ${userId} AND updated_at > ${sinceMs}
          ORDER BY updated_at ASC
        `,
        txn`
          SELECT * FROM spleet_headers
          WHERE user_id = ${userId} AND updated_at > ${sinceMs}
          ORDER BY updated_at ASC
        `,
        txn`
          SELECT * FROM spleet_tasks
          WHERE user_id = ${userId} AND updated_at > ${sinceMs}
          ORDER BY updated_at ASC
        `,
      ],
      { readOnly: true }
    );

    return {
      tasks: (taskRows as Row[]).map(mapTaskRow),
      spleetHeaders: (headerRows as Row[]).map(mapHeaderRow),
      spleetTasks: (spleetTaskRows as Row[]).map(mapSpleetTaskRow),
    };
  }

  async pushChanges(userId: string, changes: SyncChanges): Promise<void> {
    const headers = deduplicateLatest(changes.spleetHeaders);
    const spleetTasks = deduplicateLatest(changes.spleetTasks);
    const tasks = deduplicateLatest(changes.tasks);

    if (headers.length === 0 && spleetTasks.length === 0 && tasks.length === 0) {
      return;
    }

    const sql = this.getSql();
    await sql.transaction((txn) => {
      const queries: NeonQueryInTransaction[] = [];

      // 1. Headers primero (para respetar FK de spleet_tasks)
      if (headers.length > 0) {
        queries.push(buildUpsertHeadersQuery(txn, userId, headers));
      }

      // 2. Spleet tasks
      if (spleetTasks.length > 0) {
        queries.push(buildUpsertSpleetTasksQuery(txn, userId, spleetTasks));
      }

      // 3. Tasks (con reminders embebidos en JSONB)
      if (tasks.length > 0) {
        queries.push(buildUpsertTasksQuery(txn, userId, tasks));
      }

      return queries;
    });
  }

  async upsertTasks(userId: string, tasks: readonly TaskRecord[]): Promise<void> {
    const uniqueTasks = deduplicateLatest(tasks);
    if (uniqueTasks.length === 0) {
      return;
    }

    const sql = this.getSql();
    await sql.transaction((txn) => [buildUpsertTasksQuery(txn, userId, uniqueTasks)]);
  }

  async getActiveTasksBetweenDates(
    userId: string,
    startDateIso: string,
    endDateIso: string
  ): Promise<TaskRecord[]> {
    const sql = this.getSql();
    const startTs = `${startDateIso}T00:00:00`;
    const endTs = `${endDateIso}T23:59:59`;
    const rows = await sql`
      SELECT * FROM tasks
      WHERE user_id = ${userId}
        AND deleted_at IS NULL
        AND is_template = FALSE
        AND deadline >= ${startTs}
        AND deadline <= ${endTs}
      ORDER BY deadline ASC, start_time ASC
    `;
    return (rows as Row[]).map(mapTaskRow);
  }

  async getActiveRemains(userId: string): Promise<TaskRecord[]> {
    const sql = this.getSql();
    const rows = await sql`
      SELECT * FROM tasks
      WHERE user_id = ${userId}
        AND deleted_at IS NULL
        AND is_template = FALSE
        AND is_completed = FALSE
        AND is_event = FALSE
      ORDER BY
        CASE priority WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 WHEN 'LOW' THEN 3 ELSE 4 END ASC,
        deadline ASC
    `;
    return (rows as Row[]).map(mapTaskRow);
  }

  async getTaskBySyncId(userId: string, syncId: string): Promise<TaskRecord | null> {
    const sql = this.getSql();
    const rows = await sql`
      SELECT * FROM tasks
      WHERE user_id = ${userId} AND sync_id = ${syncId}
      LIMIT 1
    `;
    const list = rows as Row[];
    return list.length > 0 ? mapTaskRow(list[0]) : null;
  }

  async softDeleteTask(userId: string, syncId: string, deletedAtMs: number): Promise<boolean> {
    const sql = this.getSql();
    const rows = await sql`
      UPDATE tasks
      SET deleted_at = ${deletedAtMs}, updated_at = ${deletedAtMs}
      WHERE user_id = ${userId} AND sync_id = ${syncId} AND deleted_at IS NULL
      RETURNING sync_id
    `;
    return (rows as Row[]).length > 0;
  }

  async softDeleteTasks(
    userId: string,
    syncIds: readonly string[],
    deletedAtMs: number
  ): Promise<string[]> {
    const uniqueIds = Array.from(new Set(syncIds.filter((id) => id.trim().length > 0)));
    if (uniqueIds.length === 0) {
      return [];
    }
    const sql = this.getSql();
    const rows = await sql`
      UPDATE tasks
      SET deleted_at = ${deletedAtMs}, updated_at = ${deletedAtMs}
      WHERE user_id = ${userId}
        AND sync_id = ANY(${uniqueIds}::text[])
        AND deleted_at IS NULL
      RETURNING sync_id
    `;
    return (rows as Row[]).map((r) => String(r.sync_id));
  }

  async listActiveSpleetHeaders(userId: string): Promise<SpleetHeaderRecord[]> {
    const sql = this.getSql();
    const rows = await sql`
      SELECT * FROM spleet_headers
      WHERE user_id = ${userId} AND deleted_at IS NULL
      ORDER BY name ASC
    `;
    return (rows as Row[]).map(mapHeaderRow);
  }

  async getActiveSpleetTasks(userId: string, headerSyncId: string): Promise<SpleetTaskRecord[]> {
    const sql = this.getSql();
    const rows = await sql`
      SELECT * FROM spleet_tasks
      WHERE user_id = ${userId}
        AND header_sync_id = ${headerSyncId}
        AND deleted_at IS NULL
      ORDER BY day_of_week ASC, start_time ASC
    `;
    return (rows as Row[]).map(mapSpleetTaskRow);
  }
}

/**
 * Deduplica registros por `syncId` conservando el de mayor `updatedAt`
 * para evitar el error de PostgreSQL "ON CONFLICT DO UPDATE command cannot affect row a second time".
 */
export function deduplicateLatest<T extends { syncId: string; updatedAt: number }>(
  records: readonly T[]
): T[] {
  const byId = new Map<string, T>();
  for (const item of records) {
    const existing = byId.get(item.syncId);
    if (!existing || item.updatedAt >= existing.updatedAt) {
      byId.set(item.syncId, item);
    }
  }
  return Array.from(byId.values());
}

function buildUpsertHeadersQuery(
  sql: SqlTxn,
  userId: string,
  headers: readonly SpleetHeaderRecord[]
) {
  const payload = JSON.stringify(
    headers.map((h) => ({
      sync_id: h.syncId,
      name: h.name,
      updated_at: h.updatedAt,
      deleted_at: h.deletedAt,
    }))
  );

  return sql`
    INSERT INTO spleet_headers (sync_id, user_id, name, updated_at, deleted_at)
    SELECT x.sync_id, ${userId}, x.name, x.updated_at, x.deleted_at
    FROM jsonb_to_recordset(${payload}::jsonb) AS x(
      sync_id TEXT,
      name TEXT,
      updated_at BIGINT,
      deleted_at BIGINT
    )
    ON CONFLICT (user_id, sync_id) DO UPDATE SET
      name = EXCLUDED.name,
      updated_at = EXCLUDED.updated_at,
      deleted_at = EXCLUDED.deleted_at
    WHERE EXCLUDED.updated_at >= spleet_headers.updated_at
  `;
}

function buildUpsertSpleetTasksQuery(
  sql: SqlTxn,
  userId: string,
  spleetTasks: readonly SpleetTaskRecord[]
) {
  const payload = JSON.stringify(
    spleetTasks.map((st) => ({
      sync_id: st.syncId,
      header_sync_id: st.headerSyncId,
      title: st.title,
      priority: st.priority,
      has_time_block: st.hasTimeBlock,
      start_time: st.startTime,
      end_time: st.endTime,
      day_of_week: st.dayOfWeek,
      is_event: st.isEvent,
      is_important: st.isImportant,
      updated_at: st.updatedAt,
      deleted_at: st.deletedAt,
    }))
  );

  return sql`
    INSERT INTO spleet_tasks (
      sync_id, user_id, header_sync_id, title, priority, has_time_block,
      start_time, end_time, day_of_week, is_event, is_important, updated_at, deleted_at
    )
    SELECT
      x.sync_id, ${userId}, x.header_sync_id, x.title, x.priority, x.has_time_block,
      x.start_time, x.end_time, x.day_of_week, x.is_event, x.is_important,
      x.updated_at, x.deleted_at
    FROM jsonb_to_recordset(${payload}::jsonb) AS x(
      sync_id TEXT,
      header_sync_id TEXT,
      title TEXT,
      priority TEXT,
      has_time_block BOOLEAN,
      start_time TEXT,
      end_time TEXT,
      day_of_week INTEGER,
      is_event BOOLEAN,
      is_important BOOLEAN,
      updated_at BIGINT,
      deleted_at BIGINT
    )
    ON CONFLICT (user_id, sync_id) DO UPDATE SET
      header_sync_id = EXCLUDED.header_sync_id,
      title = EXCLUDED.title,
      priority = EXCLUDED.priority,
      has_time_block = EXCLUDED.has_time_block,
      start_time = EXCLUDED.start_time,
      end_time = EXCLUDED.end_time,
      day_of_week = EXCLUDED.day_of_week,
      is_event = EXCLUDED.is_event,
      is_important = EXCLUDED.is_important,
      updated_at = EXCLUDED.updated_at,
      deleted_at = EXCLUDED.deleted_at
    WHERE EXCLUDED.updated_at >= spleet_tasks.updated_at
  `;
}

function buildUpsertTasksQuery(
  sql: SqlTxn,
  userId: string,
  tasks: readonly TaskRecord[]
) {
  const payload = JSON.stringify(
    tasks.map((t) => ({
      sync_id: t.syncId,
      title: t.title,
      is_completed: t.isCompleted,
      priority: t.priority,
      deadline: t.deadline,
      has_time_block: t.hasTimeBlock,
      start_time: t.startTime,
      end_time: t.endTime,
      is_template: t.isTemplate,
      day_of_week: t.dayOfWeek,
      reprogrammed_count: t.reprogrammedCount,
      has_collision: t.hasCollision,
      is_event: t.isEvent,
      is_important: t.isImportant,
      important_color: t.importantColor,
      reminders: t.reminders ?? [],
      updated_at: t.updatedAt,
      deleted_at: t.deletedAt,
    }))
  );

  return sql`
    INSERT INTO tasks (
      sync_id, user_id, title, is_completed, priority, deadline,
      has_time_block, start_time, end_time, is_template, day_of_week,
      reprogrammed_count, has_collision, is_event, is_important,
      important_color, reminders, updated_at, deleted_at
    )
    SELECT
      x.sync_id, ${userId}, x.title, x.is_completed, x.priority, x.deadline,
      x.has_time_block, x.start_time, x.end_time, x.is_template, x.day_of_week,
      x.reprogrammed_count, x.has_collision, x.is_event, x.is_important,
      x.important_color, COALESCE(x.reminders, '[]'::jsonb), x.updated_at, x.deleted_at
    FROM jsonb_to_recordset(${payload}::jsonb) AS x(
      sync_id TEXT,
      title TEXT,
      is_completed BOOLEAN,
      priority TEXT,
      deadline TEXT,
      has_time_block BOOLEAN,
      start_time TEXT,
      end_time TEXT,
      is_template BOOLEAN,
      day_of_week INTEGER,
      reprogrammed_count INTEGER,
      has_collision BOOLEAN,
      is_event BOOLEAN,
      is_important BOOLEAN,
      important_color TEXT,
      reminders JSONB,
      updated_at BIGINT,
      deleted_at BIGINT
    )
    ON CONFLICT (user_id, sync_id) DO UPDATE SET
      title = EXCLUDED.title,
      is_completed = EXCLUDED.is_completed,
      priority = EXCLUDED.priority,
      deadline = EXCLUDED.deadline,
      has_time_block = EXCLUDED.has_time_block,
      start_time = EXCLUDED.start_time,
      end_time = EXCLUDED.end_time,
      is_template = EXCLUDED.is_template,
      day_of_week = EXCLUDED.day_of_week,
      reprogrammed_count = EXCLUDED.reprogrammed_count,
      has_collision = EXCLUDED.has_collision,
      is_event = EXCLUDED.is_event,
      is_important = EXCLUDED.is_important,
      important_color = EXCLUDED.important_color,
      reminders = EXCLUDED.reminders,
      updated_at = EXCLUDED.updated_at,
      deleted_at = EXCLUDED.deleted_at
    WHERE EXCLUDED.updated_at >= tasks.updated_at
  `;
}

function mapTaskRow(row: Row): TaskRecord {
  return {
    syncId: String(row.sync_id),
    userId: String(row.user_id),
    title: String(row.title),
    isCompleted: Boolean(row.is_completed),
    priority: (row.priority as Priority | null) ?? null,
    deadline: row.deadline != null ? String(row.deadline) : null,
    hasTimeBlock: Boolean(row.has_time_block),
    startTime: row.start_time != null ? String(row.start_time) : null,
    endTime: row.end_time != null ? String(row.end_time) : null,
    isTemplate: Boolean(row.is_template),
    dayOfWeek: row.day_of_week != null ? Number(row.day_of_week) : null,
    reprogrammedCount: Number(row.reprogrammed_count ?? 0),
    hasCollision: Boolean(row.has_collision),
    isEvent: Boolean(row.is_event),
    isImportant: Boolean(row.is_important),
    importantColor: row.important_color != null ? String(row.important_color) : null,
    reminders: parseReminders(row.reminders),
    updatedAt: Number(row.updated_at),
    deletedAt: row.deleted_at != null ? Number(row.deleted_at) : null,
  };
}

function parseReminders(raw: unknown): TaskReminder[] {
  if (Array.isArray(raw)) {
    return raw as TaskReminder[];
  }
  if (typeof raw === "string") {
    try {
      const parsed = JSON.parse(raw);
      return Array.isArray(parsed) ? (parsed as TaskReminder[]) : [];
    } catch {
      return [];
    }
  }
  return [];
}

function mapHeaderRow(row: Row): SpleetHeaderRecord {
  return {
    syncId: String(row.sync_id),
    userId: String(row.user_id),
    name: String(row.name),
    updatedAt: Number(row.updated_at),
    deletedAt: row.deleted_at != null ? Number(row.deleted_at) : null,
  };
}

function mapSpleetTaskRow(row: Row): SpleetTaskRecord {
  return {
    syncId: String(row.sync_id),
    userId: String(row.user_id),
    headerSyncId: String(row.header_sync_id),
    title: String(row.title),
    priority: (row.priority as Priority | null) ?? null,
    hasTimeBlock: Boolean(row.has_time_block),
    startTime: row.start_time != null ? String(row.start_time) : null,
    endTime: row.end_time != null ? String(row.end_time) : null,
    dayOfWeek: Number(row.day_of_week),
    isEvent: Boolean(row.is_event),
    isImportant: Boolean(row.is_important),
    updatedAt: Number(row.updated_at),
    deletedAt: row.deleted_at != null ? Number(row.deleted_at) : null,
  };
}
