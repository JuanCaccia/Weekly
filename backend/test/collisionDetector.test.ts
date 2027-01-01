import { describe, expect, it } from "vitest";
import { hasCollision, validateTimeRange } from "../src/domain/collisionDetector.js";
import { findFreeSlots } from "../src/domain/freeSlotFinder.js";

describe("CollisionDetector & FreeSlotFinder", () => {
  it("allows adjacent slots without collision", () => {
    const existing = [{ startTime: "09:00", endTime: "10:00" }];
    expect(hasCollision("10:00", "11:00", existing)).toBe(false);
    expect(hasCollision("08:00", "09:00", existing)).toBe(false);
  });

  it("treats 00:00 end time as midnight 24:00 (Engram 001)", () => {
    const existing = [{ startTime: "22:00", endTime: "00:00" }];
    expect(hasCollision("23:00", "23:30", existing)).toBe(true);
    expect(hasCollision("21:00", "22:00", existing)).toBe(false);
    expect(() => validateTimeRange("23:00", "00:00")).not.toThrow();
    expect(() => validateTimeRange("15:00", "14:00")).toThrow();
  });

  it("computes free slots cleanly between busy intervals", () => {
    const busy = [
      { startTime: "09:00", endTime: "10:30" },
      { startTime: "14:00", endTime: "16:00" },
    ];
    const slots = findFreeSlots(busy, 60, "08:00", "18:00");
    expect(slots).toEqual([
      { startTime: "08:00", endTime: "09:00", durationMinutes: 60 },
      { startTime: "10:30", endTime: "14:00", durationMinutes: 210 },
      { startTime: "16:00", endTime: "18:00", durationMinutes: 120 },
    ]);
  });
});
