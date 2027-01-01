import type {
  SpleetHeaderRecord,
  SpleetTaskRecord,
  SyncChanges,
  TaskRecord,
} from "../src/domain/models.js";
import type { WeeklyStorePort } from "../src/ports/weeklyStorePort.js";

/**
 * Implementación en memoria de WeeklyStorePort para tests rápidos y deterministas (sin DB real).
 */
export class InMemoryWeeklyStore implements WeeklyStorePort {
  readonly tasks = new Map<string, TaskRecord>();
  readonly headers = new Map<string, SpleetHeaderRecord>();
  readonly spleetTasks = new Map<string, SpleetTaskRecord>();

  private key(userId: string, syncId: string): string {
    return `${userId}:${syncId}`;
  }

  async pullChanges(userId: string, sinceMs: number): Promise<SyncChanges> {
    return {
      tasks: [...this.tasks.values()].filter((t) => t.userId === userId && t.updatedAt > sinceMs),
      spleetHeaders: [...this.headers.values()].filter(
        (h) => h.userId === userId && h.updatedAt > sinceMs
      ),
      spleetTasks: [...this.spleetTasks.values()].filter(
        (st) => st.userId === userId && st.updatedAt > sinceMs
      ),
    };
  }

  async pushChanges(userId: string, changes: SyncChanges): Promise<void> {
    for (const h of changes.spleetHeaders) {
      const k = this.key(userId, h.syncId);
      const prev = this.headers.get(k);
      if (!prev || h.updatedAt >= prev.updatedAt) {
        this.headers.set(k, { ...h, userId });
      }
    }
    for (const st of changes.spleetTasks) {
      const k = this.key(userId, st.syncId);
      const prev = this.spleetTasks.get(k);
      if (!prev || st.updatedAt >= prev.updatedAt) {
        this.spleetTasks.set(k, { ...st, userId });
      }
    }
    await this.upsertTasks(userId, changes.tasks);
  }

  async upsertTasks(userId: string, tasks: readonly TaskRecord[]): Promise<void> {
    for (const t of tasks) {
      const k = this.key(userId, t.syncId);
      const prev = this.tasks.get(k);
      if (!prev || t.updatedAt >= prev.updatedAt) {
        this.tasks.set(k, { ...t, userId });
      }
    }
  }

  async getActiveTasksBetweenDates(
    userId: string,
    startDateIso: string,
    endDateIso: string
  ): Promise<TaskRecord[]> {
    const startTs = `${startDateIso}T00:00:00`;
    const endTs = `${endDateIso}T23:59:59`;
    return [...this.tasks.values()]
      .filter(
        (t) =>
          t.userId === userId &&
          t.deletedAt === null &&
          !t.isTemplate &&
          t.deadline !== null &&
          t.deadline >= startTs &&
          t.deadline <= endTs
      )
      .sort((a, b) => (a.deadline ?? "").localeCompare(b.deadline ?? ""));
  }

  async getActiveRemains(userId: string): Promise<TaskRecord[]> {
    const rank = (p: string | null) => (p === "HIGH" ? 1 : p === "MEDIUM" ? 2 : p === "LOW" ? 3 : 4);
    return [...this.tasks.values()]
      .filter(
        (t) =>
          t.userId === userId &&
          t.deletedAt === null &&
          !t.isTemplate &&
          !t.isCompleted &&
          !t.isEvent
      )
      .sort((a, b) => rank(a.priority) - rank(b.priority));
  }

  async getTaskBySyncId(userId: string, syncId: string): Promise<TaskRecord | null> {
    return this.tasks.get(this.key(userId, syncId)) ?? null;
  }

  async softDeleteTask(userId: string, syncId: string, deletedAtMs: number): Promise<boolean> {
    const k = this.key(userId, syncId);
    const existing = this.tasks.get(k);
    if (!existing || existing.deletedAt !== null) return false;
    this.tasks.set(k, { ...existing, deletedAt: deletedAtMs, updatedAt: deletedAtMs });
    return true;
  }

  async softDeleteTasks(
    userId: string,
    syncIds: readonly string[],
    deletedAtMs: number
  ): Promise<string[]> {
    const deleted: string[] = [];
    for (const id of new Set(syncIds)) {
      if (await this.softDeleteTask(userId, id, deletedAtMs)) {
        deleted.push(id);
      }
    }
    return deleted;
  }

  async listActiveSpleetHeaders(userId: string): Promise<SpleetHeaderRecord[]> {
    return [...this.headers.values()].filter((h) => h.userId === userId && h.deletedAt === null);
  }

  async getActiveSpleetTasks(userId: string, headerSyncId: string): Promise<SpleetTaskRecord[]> {
    return [...this.spleetTasks.values()].filter(
      (st) => st.userId === userId && st.headerSyncId === headerSyncId && st.deletedAt === null
    );
  }
}
