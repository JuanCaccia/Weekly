export type Priority = "HIGH" | "MEDIUM" | "LOW";

export interface TaskReminder {
  minutesBefore: number | null;
  dayOfWeek: number | null;
  specificTime: string | null; // HH:mm
  specificDate: string | null; // YYYY-MM-DD
}

export interface TimeSlot {
  startTime: string | null; // HH:mm or HH:mm:ss
  endTime: string | null;   // HH:mm or HH:mm:ss (00:00 treated as 24:00)
}

export interface TaskRecord extends TimeSlot {
  syncId: string;
  userId: string;
  title: string;
  isCompleted: boolean;
  priority: Priority | null;
  deadline: string | null; // ISO LocalDateTime YYYY-MM-DDTHH:mm:ss
  hasTimeBlock: boolean;
  isTemplate: boolean;
  dayOfWeek: number | null;
  reprogrammedCount: number;
  hasCollision: boolean;
  isEvent: boolean;
  isImportant: boolean;
  importantColor: string | null;
  reminders: TaskReminder[];
  updatedAt: number;       // Epoch millis
  deletedAt: number | null;
}

export interface SpleetHeaderRecord {
  syncId: string;
  userId: string;
  name: string;
  updatedAt: number;
  deletedAt: number | null;
}

export interface SpleetTaskRecord extends TimeSlot {
  syncId: string;
  userId: string;
  headerSyncId: string;
  title: string;
  priority: Priority | null;
  hasTimeBlock: boolean;
  dayOfWeek: number; // 1 = Monday .. 7 = Sunday
  isEvent: boolean;
  isImportant: boolean;
  updatedAt: number;
  deletedAt: number | null;
}

export interface FreeSlot {
  startTime: string; // HH:mm
  endTime: string;   // HH:mm (00:00 = midnight end of day)
  durationMinutes: number;
}

export interface DaySchedule {
  date: string; // YYYY-MM-DD
  dayOfWeek: number;
  tasks: TaskRecord[];
  freeSlots: FreeSlot[];
}

export interface SyncChanges {
  tasks: TaskRecord[];
  spleetHeaders: SpleetHeaderRecord[];
  spleetTasks: SpleetTaskRecord[];
}

export interface SyncRequest {
  since: number;
  changes: SyncChanges;
}

export interface SyncResponse {
  serverTime: number;
  changes: SyncChanges;
}

export interface CreateTaskInput {
  title: string;
  date: string; // YYYY-MM-DD
  isEvent?: boolean;
  priority?: Priority | null;
  isImportant?: boolean;
  importantColor?: string | null;
  hasTimeBlock?: boolean;
  startTime?: string | null; // HH:mm
  endTime?: string | null;   // HH:mm
  reminders?: TaskReminder[];
}

export interface UpdateTaskInput {
  syncId: string;
  title?: string;
  date?: string; // YYYY-MM-DD
  isCompleted?: boolean;
  isEvent?: boolean;
  priority?: Priority | null;
  isImportant?: boolean;
  importantColor?: string | null;
  hasTimeBlock?: boolean;
  startTime?: string | null;
  endTime?: string | null;
  reminders?: TaskReminder[];
}

export interface ProjectionResult {
  savedTasks: TaskRecord[];
  skippedCollisions: string[];
}

export interface SaveSpleetTaskInput {
  title: string;
  dayOfWeek: number; // 1 = Monday .. 7 = Sunday
  isEvent?: boolean;
  priority?: Priority | null;
  isImportant?: boolean;
  hasTimeBlock?: boolean;
  startTime?: string | null;
  endTime?: string | null;
}

export interface SaveSpleetInput {
  headerSyncId?: string;
  name: string;
  tasks: readonly SaveSpleetTaskInput[];
}

export interface PlanningContext {
  weekStart: string;
  weekEnd: string;
  days: DaySchedule[];
  remains: TaskRecord[];
  spleets: SpleetHeaderRecord[];
}
