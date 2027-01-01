import { neon, type NeonQueryFunction } from "@neondatabase/serverless";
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

/**
 * Adaptador de salida sobre Neon PostgreSQL usando el driver serverless sobre HTTP
 * (compatible nativo con Cloudflare Workers sin conexiones TCP persistentes).
 */
export class NeonPostgresStore implements WeeklyStorePort {
  private readonly sql: NeonQueryFunction<false, false>;

  constructor(databaseUrl: string) {
    this.sql = neon(databaseUrl);
  }

  async pullChanges(userId: string, sinceMs: number): Promise<SyncChanges> {
    const [taskRows, headerRows, spleetTaskRows] = await Promise.all([
      this.sql`
        SELECT * FROM tasks
        WHERE user_id = ${userId} AND updated_at > ${sinceMs}
        ORDER BY updated_at ASC
      `,
      this.sql`
        SELECT * FROM spleet_headers
        WHERE user_id = ${userId} AND updated_at > ${sinceMs}
        ORDER BY updated_at ASC
      `,
      this.sql`
        SELECT * FROM spleet_tasks
        WHERE user_id = ${userId} AND updated_at > ${sinceMs}
        ORDER BY updated_at ASC
      `,
    ]);

    return {
      tasks: (taskRows as Row[]).map(mapTaskRow),
      spleetHeaders: (headerRows as Row[]).map(mapHeaderRow),
      spleetTasks: (spleetTaskRows as Row[]).map(mapSpleetTaskRow),
    };
  }

  async pushChanges(userId: string, changes: SyncChanges): Promise<void> {
    // 1. Headers primero (para respetar FK de spleet_tasks)
    for (const header of changes.spleetHeaders) {
      await this.sql`
        INSERT INTO spleet_headers (sync_id, user_id, name, updated_at, deleted_at)
        VALUES (${header.syncId}, ${userId}, ${header.name}, ${header.updatedAt}, ${header.deletedAt})
        ON CONFLICT (user_id, sync_id) DO UPDATE SET
          name = EXCLUDED.name,
          updated_at = EXCLUDED.updated_at,
          deleted_at = EXCLUDED.deleted_at
        WHERE EXCLUDED.updated_at >= spleet_headers.updated_at
      `;
    }

    // 2. Spleet tasks
    for (const st of changes.spleetTasks) {
      await this.sql`
        INSERT INTO spleet_tasks (
          sync_id, user_id, header_sync_id, title, priority, has_time_block,
          start_time, end_time, day_of_week, is_event, is_important, updated_at, deleted_at
        )
        VALUES (
          ${st.syncId}, ${userId}, ${st.headerSyncId}, ${st.title}, ${st.priority}, ${st.hasTimeBlock},
          ${st.startTime}, ${st.endTime}, ${st.dayOfWeek}, ${st.isEvent}, ${st.isImportant},
          ${st.updatedAt}, ${st.deletedAt}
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

    // 3. Tasks (con reminders embebidos en JSONB)
    await this.upsertTasks(userId, changes.tasks);
  }

  async upsertTasks(userId: string, tasks: readonly TaskRecord[]): Promise<void> {
    for (const t of tasks) {
      const remindersJson = JSON.stringify(t.reminders ?? []);
      await this.sql`
        INSERT INTO tasks (
          sync_id, user_id, title, is_completed, priority, deadline,
          has_time_block, start_time, end_time, is_template, day_of_week,
          reprogrammed_count, has_collision, is_event, is_important,
          important_color, reminders, updated_at, deleted_at
        )
        VALUES (
          ${t.syncId}, ${userId}, ${t.title}, ${t.isCompleted}, ${t.priority}, ${t.deadline},
          ${t.hasTimeBlock}, ${t.startTime}, ${t.endTime}, ${t.isTemplate}, ${t.dayOfWeek},
          ${t.reprogrammedCount}, ${t.hasCollision}, ${t.isEvent}, ${t.isImportant},
          ${t.importantColor}, ${remindersJson}::jsonb, ${t.updatedAt}, ${t.deletedAt}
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
  }

  async getActiveTasksBetweenDates(
    userId: string,
    startDateIso: string,
    endDateIso: string
  ): Promise<TaskRecord[]> {
    const startTs = `${startDateIso}T00:00:00`;
    const endTs = `${endDateIso}T23:59:59`;
    const rows = await this.sql`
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
    const rows = await this.sql`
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
    const rows = await this.sql`
      SELECT * FROM tasks
      WHERE user_id = ${userId} AND sync_id = ${syncId}
      LIMIT 1
    `;
    const list = rows as Row[];
    return list.length > 0 ? mapTaskRow(list[0]) : null;
  }

  async softDeleteTask(userId: string, syncId: string, deletedAtMs: number): Promise<boolean> {
    const rows = await this.sql`
      UPDATE tasks
      SET deleted_at = ${deletedAtMs}, updated_at = ${deletedAtMs}
      WHERE user_id = ${userId} AND sync_id = ${syncId} AND deleted_at IS NULL
      RETURNING sync_id
    `;
    return (rows as Row[]).length > 0;
  }

  async listActiveSpleetHeaders(userId: string): Promise<SpleetHeaderRecord[]> {
    const rows = await this.sql`
      SELECT * FROM spleet_headers
      WHERE user_id = ${userId} AND deleted_at IS NULL
      ORDER BY name ASC
    `;
    return (rows as Row[]).map(mapHeaderRow);
  }

  async getActiveSpleetTasks(userId: string, headerSyncId: string): Promise<SpleetTaskRecord[]> {
    const rows = await this.sql`
      SELECT * FROM spleet_tasks
      WHERE user_id = ${userId}
        AND header_sync_id = ${headerSyncId}
        AND deleted_at IS NULL
      ORDER BY day_of_week ASC, start_time ASC
    `;
    return (rows as Row[]).map(mapSpleetTaskRow);
  }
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
