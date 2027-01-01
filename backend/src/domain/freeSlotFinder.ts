import type { FreeSlot, TimeSlot } from "./models.js";
import { formatMinutes, parseEndMinutes, parseStartMinutes } from "./collisionDetector.js";

/**
 * Calcula todos los huecos libres de un día dentro de la ventana [windowStart, windowEnd]
 * que tengan al menos `minDurationMinutes` minutos disponibles.
 */
export function findFreeSlots(
  existingSlots: readonly TimeSlot[],
  minDurationMinutes = 30,
  windowStart = "07:00",
  windowEnd = "23:00"
): FreeSlot[] {
  const minStart = parseStartMinutes(windowStart);
  const maxEnd = parseEndMinutes(windowEnd);
  if (minStart >= maxEnd || minDurationMinutes <= 0) {
    return [];
  }

  const busy: Array<{ start: number; end: number }> = [];
  for (const slot of existingSlots) {
    if (!slot.startTime || !slot.endTime) continue;
    const s = Math.max(minStart, parseStartMinutes(slot.startTime));
    const e = Math.min(maxEnd, parseEndMinutes(slot.endTime));
    if (s < e) {
      busy.push({ start: s, end: e });
    }
  }

  busy.sort((a, b) => a.start - b.start);

  // Fusionar intervalos ocupados superpuestos o adyacentes
  const merged: Array<{ start: number; end: number }> = [];
  for (const interval of busy) {
    const last = merged[merged.length - 1];
    if (!last || interval.start > last.end) {
      merged.push({ ...interval });
    } else if (interval.end > last.end) {
      last.end = interval.end;
    }
  }

  const free: FreeSlot[] = [];
  let cursor = minStart;

  for (const interval of merged) {
    if (interval.start - cursor >= minDurationMinutes) {
      free.push({
        startTime: formatMinutes(cursor),
        endTime: formatMinutes(interval.start),
        durationMinutes: interval.start - cursor,
      });
    }
    if (interval.end > cursor) {
      cursor = interval.end;
    }
  }

  if (maxEnd - cursor >= minDurationMinutes) {
    free.push({
      startTime: formatMinutes(cursor),
      endTime: formatMinutes(maxEnd),
      durationMinutes: maxEnd - cursor,
    });
  }

  return free;
}
