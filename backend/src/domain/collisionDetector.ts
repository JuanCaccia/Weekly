import type { TimeSlot } from "./models.js";

/**
 * Convierte "HH:mm" o "HH:mm:ss" a minutos desde medianoche [0, 1439].
 */
export function parseStartMinutes(time: string): number {
  const parts = time.trim().split(":");
  if (parts.length < 2) {
    throw new Error(`Formato de hora inválido: "${time}". Esperado HH:mm`);
  }
  const h = Number(parts[0]);
  const m = Number(parts[1]);
  if (!Number.isInteger(h) || !Number.isInteger(m) || h < 0 || h > 23 || m < 0 || m > 59) {
    throw new Error(`Hora fuera de rango: "${time}"`);
  }
  return h * 60 + m;
}

/**
 * Convierte una hora de fin a minutos desde medianoche.
 * Siguiendo el Engram 001 de Weekly: "00:00" como hora de fin representa 24:00 (1440 min).
 */
export function parseEndMinutes(time: string): number {
  const mins = parseStartMinutes(time);
  return mins === 0 ? 1440 : mins;
}

/**
 * Normaliza minutos [0, 1440] a formato "HH:mm" ("00:00" para 0 y 1440).
 */
export function formatMinutes(totalMinutes: number): string {
  const clamped = Math.max(0, Math.min(1440, Math.round(totalMinutes)));
  if (clamped === 1440) return "00:00";
  const h = Math.floor(clamped / 60);
  const m = clamped % 60;
  return `${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}`;
}

export function normalizeTime(time: string | null | undefined): string | null {
  if (!time) return null;
  const mins = parseStartMinutes(time);
  return formatMinutes(mins);
}

/**
 * Valida que un rango horario sea coherente (start < end, considerando 00:00 como 24:00).
 */
export function validateTimeRange(startTime: string, endTime: string): void {
  const startMin = parseStartMinutes(startTime);
  const endMin = parseEndMinutes(endTime);
  if (startMin >= endMin) {
    throw new Error(`La hora de inicio (${startTime}) debe ser anterior a la de fin (${endTime}).`);
  }
}

/**
 * Detector de colisiones horarias (paridad exacta con com.example.weekly.domain.CollisionDetector).
 */
export function hasCollision(
  newStart: string | null | undefined,
  newEnd: string | null | undefined,
  existingSlots: readonly TimeSlot[]
): boolean {
  if (!newStart || !newEnd || existingSlots.length === 0) {
    return false;
  }

  const newStartMin = parseStartMinutes(newStart);
  const newEndMin = parseEndMinutes(newEnd);

  for (const slot of existingSlots) {
    if (!slot.startTime || !slot.endTime) continue;
    const slotStartMin = parseStartMinutes(slot.startTime);
    const slotEndMin = parseEndMinutes(slot.endTime);

    if (newStartMin < slotEndMin && newEndMin > slotStartMin) {
      return true;
    }
  }
  return false;
}
