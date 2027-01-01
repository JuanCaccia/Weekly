import type { SpleetTaskRecord, TaskRecord, TimeSlot } from "./models.js";
import { hasCollision } from "./collisionDetector.js";

const DAY_NAMES_ES = ["", "Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado", "Domingo"];

export function addDaysIso(isoDate: string, days: number): string {
  const [y, m, d] = isoDate.split("-").map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d + days));
  const yy = dt.getUTCFullYear();
  const mm = String(dt.getUTCMonth() + 1).padStart(2, "0");
  const dd = String(dt.getUTCDate()).padStart(2, "0");
  return `${yy}-${mm}-${dd}`;
}

export function getIsoDayOfWeek(isoDate: string): number {
  const [y, m, d] = isoDate.split("-").map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d));
  const day = dt.getUTCDay(); // 0 = Sunday .. 6 = Saturday
  return day === 0 ? 7 : day; // 1 = Monday .. 7 = Sunday
}

export function toMondayIso(isoDate: string): string {
  const dow = getIsoDayOfWeek(isoDate);
  return addDaysIso(isoDate, -(dow - 1));
}

export function buildDeadlineIso(isoDate: string, startTime: string | null): string {
  if (!startTime) {
    return `${isoDate}T00:00:00`;
  }
  const normalized = startTime.length === 5 ? `${startTime}:00` : startTime;
  return `${isoDate}T${normalized}`;
}

/**
 * Proyecta una plantilla Spleet sobre una semana destino validando colisiones contra
 * tareas existentes y contra otras tareas del mismo lote.
 */
export function projectSpleet(
  userId: string,
  template: readonly SpleetTaskRecord[],
  targetMondayIso: string,
  existingWeekTasks: readonly TaskRecord[],
  nowMs: number,
  idFactory: () => string = () => crypto.randomUUID()
): { toSave: TaskRecord[]; skippedCollisions: string[] } {
  const slotsByDate = new Map<string, TimeSlot[]>();
  for (const existing of existingWeekTasks) {
    if (existing.deletedAt !== null || !existing.hasTimeBlock || !existing.deadline) continue;
    const date = existing.deadline.slice(0, 10);
    const list = slotsByDate.get(date) ?? [];
    list.push(existing);
    slotsByDate.set(date, list);
  }

  const toSave: TaskRecord[] = [];
  const skippedCollisions: string[] = [];

  for (const item of template) {
    if (item.deletedAt !== null) continue;
    const dayOffset = Math.max(0, Math.min(6, (item.dayOfWeek ?? 1) - 1));
    const date = addDaysIso(targetMondayIso, dayOffset);
    const daySlots = slotsByDate.get(date) ?? [];

    if (item.hasTimeBlock && item.startTime && item.endTime) {
      if (hasCollision(item.startTime, item.endTime, daySlots)) {
        const dayName = DAY_NAMES_ES[dayOffset + 1] ?? date;
        skippedCollisions.push(`${item.title} (${dayName} ${item.startTime} - ${item.endTime})`);
        continue;
      }
      daySlots.push({ startTime: item.startTime, endTime: item.endTime });
      slotsByDate.set(date, daySlots);
    }

    toSave.push({
      syncId: idFactory(),
      userId,
      title: item.title,
      isCompleted: false,
      priority: item.isEvent ? null : (item.priority ?? "MEDIUM"),
      deadline: buildDeadlineIso(date, item.hasTimeBlock ? item.startTime : null),
      hasTimeBlock: item.hasTimeBlock,
      startTime: item.hasTimeBlock ? item.startTime : null,
      endTime: item.hasTimeBlock ? item.endTime : null,
      isTemplate: false,
      dayOfWeek: item.dayOfWeek,
      reprogrammedCount: 0,
      hasCollision: false,
      isEvent: item.isEvent,
      isImportant: item.isEvent ? item.isImportant : false,
      importantColor: null,
      reminders: [],
      updatedAt: nowMs,
      deletedAt: null,
    });
  }

  return { toSave, skippedCollisions };
}
