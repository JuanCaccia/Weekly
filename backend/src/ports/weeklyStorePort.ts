import type {
  SpleetHeaderRecord,
  SpleetTaskRecord,
  SyncChanges,
  TaskRecord,
} from "../domain/models.js";

/**
 * Puerto de persistencia en la nube (Hot-Swap):
 * - Hoy: NeonPostgresStore (@neondatabase/serverless).
 * - Mañana: cualquier DB Postgres/Supabase/D1 o InMemoryWeeklyStore en tests.
 */
export interface WeeklyStorePort {
  pullChanges(userId: string, sinceMs: number): Promise<SyncChanges>;
  pushChanges(userId: string, changes: SyncChanges): Promise<void>;

  getActiveTasksBetweenDates(userId: string, startDateIso: string, endDateIso: string): Promise<TaskRecord[]>;
  getActiveRemains(userId: string): Promise<TaskRecord[]>;
  getTaskBySyncId(userId: string, syncId: string): Promise<TaskRecord | null>;
  upsertTasks(userId: string, tasks: readonly TaskRecord[]): Promise<void>;
  softDeleteTask(userId: string, syncId: string, deletedAtMs: number): Promise<boolean>;
  softDeleteTasks(userId: string, syncIds: readonly string[], deletedAtMs: number): Promise<string[]>;

  listActiveSpleetHeaders(userId: string): Promise<SpleetHeaderRecord[]>;
  getActiveSpleetTasks(userId: string, headerSyncId: string): Promise<SpleetTaskRecord[]>;
}
