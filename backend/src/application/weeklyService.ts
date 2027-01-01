import {
  hasCollision,
  normalizeTime,
  validateTimeRange,
} from "../domain/collisionDetector.js";
import { findFreeSlots } from "../domain/freeSlotFinder.js";
import type {
  CreateTaskInput,
  DaySchedule,
  FreeSlot,
  PlanningContext,
  ProjectionResult,
  SaveSpleetInput,
  SpleetHeaderRecord,
  SpleetTaskRecord,
  SyncRequest,
  SyncResponse,
  TaskRecord,
  TimeSlot,
  UpdateTaskInput,
} from "../domain/models.js";
import {
  addDaysIso,
  buildDeadlineIso,
  getIsoDayOfWeek,
  projectSpleet,
  toMondayIso,
} from "../domain/spleetProjector.js";
import type { WeeklyStorePort } from "../ports/weeklyStorePort.js";

/**
 * Capa de aplicación compartida por todos los adaptadores de entrada (HTTP Sync y MCP).
 * Centraliza validaciones, detección de colisiones y proyección de Spleets.
 */
export class WeeklyService {
  constructor(
    private readonly store: WeeklyStorePort,
    private readonly clock: () => number = () => Date.now(),
    private readonly idFactory: () => string = () => crypto.randomUUID()
  ) {}

  async sync(userId: string, request: SyncRequest): Promise<SyncResponse> {
    const serverTime = this.clock();

    // Asegurar que ningún cambio subido lleve userId distinto al autenticado
    const sanitizedPush = {
      tasks: (request.changes?.tasks ?? []).map((t) => ({
        ...t,
        userId,
        updatedAt: t.updatedAt > 0 ? t.updatedAt : serverTime,
      })),
      spleetHeaders: (request.changes?.spleetHeaders ?? []).map((h) => ({
        ...h,
        userId,
        updatedAt: h.updatedAt > 0 ? h.updatedAt : serverTime,
      })),
      spleetTasks: (request.changes?.spleetTasks ?? []).map((st) => ({
        ...st,
        userId,
        updatedAt: st.updatedAt > 0 ? st.updatedAt : serverTime,
      })),
    };

    const hasPushData =
      sanitizedPush.tasks.length > 0 ||
      sanitizedPush.spleetHeaders.length > 0 ||
      sanitizedPush.spleetTasks.length > 0;

    if (hasPushData) {
      await this.store.pushChanges(userId, sanitizedPush);
    }

    const since = Number.isFinite(request.since) ? Math.max(0, request.since) : 0;
    const changes = await this.store.pullChanges(userId, since);

    return { serverTime, changes };
  }

  async getWeekSchedule(
    userId: string,
    referenceDateIso: string,
    freeSlotMinMinutes = 30
  ): Promise<{ weekStart: string; weekEnd: string; days: DaySchedule[] }> {
    const weekStart = toMondayIso(referenceDateIso);
    const weekEnd = addDaysIso(weekStart, 6);
    const tasks = await this.store.getActiveTasksBetweenDates(userId, weekStart, weekEnd);

    const byDate = new Map<string, TaskRecord[]>();
    for (const t of tasks) {
      if (!t.deadline) continue;
      const d = t.deadline.slice(0, 10);
      const list = byDate.get(d) ?? [];
      list.push(t);
      byDate.set(d, list);
    }

    const days: DaySchedule[] = [];
    for (let i = 0; i < 7; i++) {
      const date = addDaysIso(weekStart, i);
      const dayTasks = byDate.get(date) ?? [];
      const timedSlots: TimeSlot[] = dayTasks.filter((t) => t.hasTimeBlock);
      days.push({
        date,
        dayOfWeek: i + 1,
        tasks: dayTasks,
        freeSlots: findFreeSlots(timedSlots, freeSlotMinMinutes),
      });
    }

    return { weekStart, weekEnd, days };
  }

  async findFreeSlotsForDate(
    userId: string,
    dateIso: string,
    durationMinutes = 60,
    preferredAfter = "07:00",
    preferredBefore = "23:00"
  ): Promise<FreeSlot[]> {
    const dayTasks = await this.store.getActiveTasksBetweenDates(userId, dateIso, dateIso);
    const timedSlots = dayTasks.filter((t) => t.hasTimeBlock);
    return findFreeSlots(timedSlots, durationMinutes, preferredAfter, preferredBefore);
  }

  async getRemains(userId: string): Promise<TaskRecord[]> {
    return this.store.getActiveRemains(userId);
  }

  async createTasks(
    userId: string,
    inputs: readonly CreateTaskInput[]
  ): Promise<{ created: TaskRecord[]; rejected: Array<{ title: string; reason: string }> }> {
    if (inputs.length === 0) {
      return { created: [], rejected: [] };
    }

    // Determinar rango mínimo/máximo de fechas para hacer 1 sola consulta a DB
    const dates = inputs.map((i) => i.date).sort();
    const existingTasks = await this.store.getActiveTasksBetweenDates(
      userId,
      dates[0],
      dates[dates.length - 1]
    );

    const slotsByDate = new Map<string, TimeSlot[]>();
    for (const existing of existingTasks) {
      if (!existing.hasTimeBlock || !existing.deadline) continue;
      const d = existing.deadline.slice(0, 10);
      const list = slotsByDate.get(d) ?? [];
      list.push(existing);
      slotsByDate.set(d, list);
    }

    const nowMs = this.clock();
    const created: TaskRecord[] = [];
    const rejected: Array<{ title: string; reason: string }> = [];

    for (const input of inputs) {
      const title = input.title.trim();
      if (!title) {
        rejected.push({ title: input.title, reason: "El título es obligatorio." });
        continue;
      }

      const isEvent = Boolean(input.isEvent);
      const startTime = normalizeTime(input.startTime);
      const endTime = normalizeTime(input.endTime);
      const hasTimeBlock = Boolean(input.hasTimeBlock ?? (startTime && endTime));

      if (hasTimeBlock) {
        if (!startTime || !endTime) {
          rejected.push({ title, reason: "Bloque horario incompleto: falta startTime o endTime." });
          continue;
        }
        try {
          validateTimeRange(startTime, endTime);
        } catch (err) {
          rejected.push({ title, reason: (err as Error).message });
          continue;
        }

        const daySlots = slotsByDate.get(input.date) ?? [];
        if (hasCollision(startTime, endTime, daySlots)) {
          rejected.push({
            title,
            reason: `Colisión horaria el ${input.date} entre ${startTime} y ${endTime}.`,
          });
          continue;
        }
        daySlots.push({ startTime, endTime });
        slotsByDate.set(input.date, daySlots);
      }

      const isImportant = isEvent && Boolean(input.isImportant);
      const record: TaskRecord = {
        syncId: this.idFactory(),
        userId,
        title,
        isCompleted: false,
        priority: isEvent ? null : (input.priority ?? "MEDIUM"),
        deadline: buildDeadlineIso(input.date, hasTimeBlock ? startTime : null),
        hasTimeBlock,
        startTime: hasTimeBlock ? startTime : null,
        endTime: hasTimeBlock ? endTime : null,
        isTemplate: false,
        dayOfWeek: getIsoDayOfWeek(input.date),
        reprogrammedCount: 0,
        hasCollision: false,
        isEvent,
        isImportant,
        importantColor: isImportant ? (input.importantColor ?? "lavender") : null,
        reminders: input.reminders ?? [],
        updatedAt: nowMs,
        deletedAt: null,
      };
      created.push(record);
    }

    if (created.length > 0) {
      await this.store.upsertTasks(userId, created);
    }

    return { created, rejected };
  }

  async moveOrUpdateTask(
    userId: string,
    input: UpdateTaskInput
  ): Promise<{ updated?: TaskRecord; error?: string }> {
    const existing = await this.store.getTaskBySyncId(userId, input.syncId);
    if (!existing || existing.deletedAt !== null) {
      return { error: `No se encontró ninguna actividad activa con syncId "${input.syncId}".` };
    }

    const nextDate = input.date ?? (existing.deadline ? existing.deadline.slice(0, 10) : null);
    const nextIsEvent = input.isEvent ?? existing.isEvent;
    const nextHasTimeBlock = input.hasTimeBlock ?? existing.hasTimeBlock;
    const nextStart =
      input.startTime !== undefined ? normalizeTime(input.startTime) : existing.startTime;
    const nextEnd =
      input.endTime !== undefined ? normalizeTime(input.endTime) : existing.endTime;

    if (nextHasTimeBlock) {
      if (!nextStart || !nextEnd) {
        return { error: "Una actividad con bloque horario debe tener startTime y endTime." };
      }
      try {
        validateTimeRange(nextStart, nextEnd);
      } catch (err) {
        return { error: (err as Error).message };
      }

      if (nextDate) {
        const dayTasks = await this.store.getActiveTasksBetweenDates(userId, nextDate, nextDate);
        const otherSlots = dayTasks.filter(
          (t) => t.syncId !== existing.syncId && t.hasTimeBlock
        );
        if (hasCollision(nextStart, nextEnd, otherSlots)) {
          return {
            error: `Colisión horaria el ${nextDate} entre ${nextStart} y ${nextEnd}.`,
          };
        }
      }
    }

    const nextIsImportant = nextIsEvent && (input.isImportant ?? existing.isImportant);
    const movedDate = Boolean(input.date && existing.deadline && input.date !== existing.deadline.slice(0, 10));

    const updated: TaskRecord = {
      ...existing,
      title: input.title !== undefined ? input.title.trim() : existing.title,
      isCompleted: input.isCompleted ?? existing.isCompleted,
      isEvent: nextIsEvent,
      priority: nextIsEvent
        ? null
        : (input.priority !== undefined ? input.priority : existing.priority ?? "MEDIUM"),
      isImportant: nextIsImportant,
      importantColor: nextIsImportant
        ? (input.importantColor !== undefined ? input.importantColor : existing.importantColor ?? "lavender")
        : null,
      hasTimeBlock: nextHasTimeBlock,
      startTime: nextHasTimeBlock ? nextStart : null,
      endTime: nextHasTimeBlock ? nextEnd : null,
      deadline: nextDate
        ? buildDeadlineIso(nextDate, nextHasTimeBlock ? nextStart : null)
        : existing.deadline,
      dayOfWeek: nextDate ? getIsoDayOfWeek(nextDate) : existing.dayOfWeek,
      reprogrammedCount: existing.reprogrammedCount + (movedDate ? 1 : 0),
      reminders: input.reminders ?? existing.reminders,
      updatedAt: this.clock(),
    };

    await this.store.upsertTasks(userId, [updated]);
    return { updated };
  }

  async deleteTask(userId: string, syncId: string): Promise<boolean> {
    return this.store.softDeleteTask(userId, syncId, this.clock());
  }

  async deleteTasks(
    userId: string,
    syncIds: readonly string[]
  ): Promise<{ deletedSyncIds: string[]; notFoundSyncIds: string[] }> {
    const requested = Array.from(new Set(syncIds.map((s) => s.trim()).filter(Boolean)));
    if (requested.length === 0) {
      return { deletedSyncIds: [], notFoundSyncIds: [] };
    }
    const deletedSyncIds = await this.store.softDeleteTasks(userId, requested, this.clock());
    const deletedSet = new Set(deletedSyncIds);
    const notFoundSyncIds = requested.filter((id) => !deletedSet.has(id));
    return { deletedSyncIds, notFoundSyncIds };
  }

  async batchUpdateTasks(
    userId: string,
    updates: readonly UpdateTaskInput[]
  ): Promise<{ updated: TaskRecord[]; rejected: Array<{ syncId: string; reason: string }> }> {
    const updated: TaskRecord[] = [];
    const rejected: Array<{ syncId: string; reason: string }> = [];

    for (const item of updates) {
      const res = await this.moveOrUpdateTask(userId, item);
      if (res.error) {
        rejected.push({ syncId: item.syncId, reason: res.error });
      } else if (res.updated) {
        updated.push(res.updated);
      }
    }

    return { updated, rejected };
  }

  async getPlanningContext(
    userId: string,
    referenceDateIso: string,
    freeSlotMinMinutes = 30
  ): Promise<PlanningContext> {
    const [schedule, remains, spleets] = await Promise.all([
      this.getWeekSchedule(userId, referenceDateIso, freeSlotMinMinutes),
      this.getRemains(userId),
      this.listSpleets(userId),
    ]);

    return {
      weekStart: schedule.weekStart,
      weekEnd: schedule.weekEnd,
      days: schedule.days,
      remains,
      spleets,
    };
  }

  async listSpleets(userId: string): Promise<SpleetHeaderRecord[]> {
    return this.store.listActiveSpleetHeaders(userId);
  }

  async getSpleetTasks(userId: string, headerSyncId: string): Promise<SpleetTaskRecord[]> {
    return this.store.getActiveSpleetTasks(userId, headerSyncId);
  }

  async saveSpleet(
    userId: string,
    input: SaveSpleetInput
  ): Promise<{
    header: SpleetHeaderRecord;
    savedTasks: SpleetTaskRecord[];
    rejected: Array<{ title: string; reason: string }>;
  }> {
    const name = input.name.trim();
    if (!name) {
      throw new Error("El nombre del Spleet es obligatorio.");
    }

    const nowMs = this.clock();
    const headerSyncId = input.headerSyncId?.trim() || this.idFactory();

    const header: SpleetHeaderRecord = {
      syncId: headerSyncId,
      userId,
      name,
      updatedAt: nowMs,
      deletedAt: null,
    };

    // Si estamos actualizando un Spleet existente, marcar sus tareas previas como eliminadas
    const previousTasks = input.headerSyncId
      ? await this.store.getActiveSpleetTasks(userId, headerSyncId)
      : [];
    const tombstones: SpleetTaskRecord[] = previousTasks.map((prev) => ({
      ...prev,
      updatedAt: nowMs,
      deletedAt: nowMs,
    }));

    const slotsByDay = new Map<number, TimeSlot[]>();
    const savedTasks: SpleetTaskRecord[] = [];
    const rejected: Array<{ title: string; reason: string }> = [];

    for (const item of input.tasks) {
      const title = item.title.trim();
      if (!title) {
        rejected.push({ title: item.title, reason: "El título es obligatorio." });
        continue;
      }

      const isEvent = Boolean(item.isEvent);
      const startTime = normalizeTime(item.startTime);
      const endTime = normalizeTime(item.endTime);
      const hasTimeBlock = Boolean(item.hasTimeBlock ?? (startTime && endTime));

      if (hasTimeBlock) {
        if (!startTime || !endTime) {
          rejected.push({ title, reason: "Bloque horario incompleto: falta startTime o endTime." });
          continue;
        }
        try {
          validateTimeRange(startTime, endTime);
        } catch (err) {
          rejected.push({ title, reason: (err as Error).message });
          continue;
        }

        const daySlots = slotsByDay.get(item.dayOfWeek) ?? [];
        if (hasCollision(startTime, endTime, daySlots)) {
          rejected.push({
            title,
            reason: `Colisión horaria en día ${item.dayOfWeek} entre ${startTime} y ${endTime}.`,
          });
          continue;
        }
        daySlots.push({ startTime, endTime });
        slotsByDay.set(item.dayOfWeek, daySlots);
      }

      savedTasks.push({
        syncId: this.idFactory(),
        userId,
        headerSyncId,
        title,
        priority: isEvent ? null : (item.priority ?? "MEDIUM"),
        hasTimeBlock,
        startTime: hasTimeBlock ? startTime : null,
        endTime: hasTimeBlock ? endTime : null,
        dayOfWeek: item.dayOfWeek,
        isEvent,
        isImportant: isEvent && Boolean(item.isImportant),
        updatedAt: nowMs,
        deletedAt: null,
      });
    }

    await this.store.pushChanges(userId, {
      tasks: [],
      spleetHeaders: [header],
      spleetTasks: [...tombstones, ...savedTasks],
    });

    return { header, savedTasks, rejected };
  }

  async projectSpleetToWeek(
    userId: string,
    headerSyncId: string,
    referenceDateIso: string
  ): Promise<ProjectionResult> {
    const targetMonday = toMondayIso(referenceDateIso);
    const targetSunday = addDaysIso(targetMonday, 6);
    const [template, existingWeekTasks] = await Promise.all([
      this.store.getActiveSpleetTasks(userId, headerSyncId),
      this.store.getActiveTasksBetweenDates(userId, targetMonday, targetSunday),
    ]);

    if (template.length === 0) {
      return { savedTasks: [], skippedCollisions: [] };
    }

    const { toSave, skippedCollisions } = projectSpleet(
      userId,
      template,
      targetMonday,
      existingWeekTasks,
      this.clock(),
      this.idFactory
    );

    if (toSave.length > 0) {
      await this.store.upsertTasks(userId, toSave);
    }

    return { savedTasks: toSave, skippedCollisions };
  }
}
