import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { WebStandardStreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js";
import { z } from "zod";
import type { AppContainer } from "../../container.js";
import { jsonResponse } from "./syncHttpRouter.js";

const isoDateRegex = /^\d{4}-\d{2}-\d{2}$/;
const hhmmRegex = /^\d{2}:\d{2}(:\d{2})?$/;
const priorityEnum = z.enum(["HIGH", "MEDIUM", "LOW"]);

const READ_ONLY_ANNOTATIONS = {
  readOnlyHint: true,
  destructiveHint: false,
  idempotentHint: true,
  openWorldHint: false,
} as const;

const WRITE_ANNOTATIONS = {
  readOnlyHint: false,
  destructiveHint: false,
  idempotentHint: false,
  openWorldHint: false,
} as const;

const DESTRUCTIVE_ANNOTATIONS = {
  readOnlyHint: false,
  destructiveHint: true,
  idempotentHint: true,
  openWorldHint: false,
} as const;

const reminderInputSchema = z.object({
  minutesBefore: z.number().int().nullable().default(null),
  dayOfWeek: z.number().int().min(1).max(7).nullable().default(null),
  specificTime: z.string().regex(hhmmRegex).nullable().default(null),
  specificDate: z.string().regex(isoDateRegex).nullable().default(null),
});

const createTaskInputSchema = z.object({
  title: z.string().min(1).describe("Título de la tarea o evento"),
  date: z.string().regex(isoDateRegex).describe("Fecha en formato YYYY-MM-DD"),
  isEvent: z.boolean().optional().default(false).describe("true para Evento, false para Tarea"),
  priority: priorityEnum.nullable().optional().describe("Prioridad: HIGH, MEDIUM o LOW (solo tareas)"),
  isImportant: z.boolean().optional().default(false).describe("Solo aplica a eventos importantes"),
  importantColor: z
    .string()
    .nullable()
    .optional()
    .describe("Color de evento importante: lavender, rose, amber, emerald, sky, coral"),
  hasTimeBlock: z.boolean().optional().describe("true si tiene bloque horario fijo"),
  startTime: z.string().regex(hhmmRegex).nullable().optional().describe("Hora inicio HH:mm"),
  endTime: z
    .string()
    .regex(hhmmRegex)
    .nullable()
    .optional()
    .describe("Hora fin HH:mm (00:00 representa medianoche / fin de día)"),
  reminders: z.array(reminderInputSchema).optional().describe("Lista opcional de recordatorios"),
});

const updateTaskInputSchema = z.object({
  sync_id: z.string().min(1).describe("UUID syncId de la actividad"),
  title: z.string().min(1).optional(),
  date: z.string().regex(isoDateRegex).optional().describe("Nueva fecha YYYY-MM-DD"),
  is_completed: z.boolean().optional(),
  is_event: z.boolean().optional(),
  priority: priorityEnum.nullable().optional(),
  is_important: z.boolean().optional(),
  important_color: z.string().nullable().optional(),
  has_time_block: z.boolean().optional(),
  start_time: z.string().regex(hhmmRegex).nullable().optional(),
  end_time: z.string().regex(hhmmRegex).nullable().optional(),
  reminders: z.array(reminderInputSchema).optional(),
});

const saveSpleetTaskInputSchema = z.object({
  title: z.string().min(1).describe("Título del bloque plantilla"),
  day_of_week: z.number().int().min(1).max(7).describe("Día de la semana ISO: 1=Lunes .. 7=Domingo"),
  is_event: z.boolean().optional().default(false),
  priority: priorityEnum.nullable().optional(),
  is_important: z.boolean().optional().default(false),
  has_time_block: z.boolean().optional(),
  start_time: z.string().regex(hhmmRegex).nullable().optional(),
  end_time: z.string().regex(hhmmRegex).nullable().optional(),
});

function toTextResult(data: unknown, isError = false) {
  return {
    content: [{ type: "text" as const, text: JSON.stringify(data, null, 2) }],
    ...(isError ? { isError: true } : {}),
  };
}

/**
 * Crea un servidor MCP stateless por request vinculado al `userId` autenticado.
 * Expone las 13 herramientas de Weekly (lectura, escritura en lote, borrado y gestión de Spleets)
 * delegando toda la lógica en `WeeklyService`.
 */
export function buildWeeklyMcpServer(container: AppContainer, userId: string): McpServer {
  const server = new McpServer({
    name: "weekly-mcp",
    version: "1.1.0",
  });

  // --- LECTURA (readOnlyHint: true) ---

  server.registerTool(
    "get_planning_context",
    {
      title: "Get Weekly Planning Context",
      description:
        "Devuelve en una sola llamada todo el contexto necesario para planificar una semana: agenda lunes-domingo con bloques libres, tareas pendientes (Remains) y listado de plantillas Spleets.",
      annotations: READ_ONLY_ANNOTATIONS,
      inputSchema: {
        week_start_date: z
          .string()
          .regex(isoDateRegex)
          .describe("Cualquier fecha YYYY-MM-DD dentro de la semana objetivo (se normaliza al lunes)"),
        free_slot_min_minutes: z
          .number()
          .int()
          .min(5)
          .max(720)
          .optional()
          .default(30)
          .describe("Duración mínima en minutos para reportar bloques libres"),
      },
    },
    async ({ week_start_date, free_slot_min_minutes }) => {
      const ctx = await container.service.getPlanningContext(
        userId,
        week_start_date,
        free_slot_min_minutes
      );
      return toTextResult(ctx);
    }
  );

  server.registerTool(
    "get_week_schedule",
    {
      title: "Get Week Schedule",
      description:
        "Devuelve la agenda completa de lunes a domingo para la semana que contiene la fecha indicada, incluyendo tareas, eventos y bloques libres por día.",
      annotations: READ_ONLY_ANNOTATIONS,
      inputSchema: {
        week_start_date: z
          .string()
          .regex(isoDateRegex)
          .describe("Cualquier fecha YYYY-MM-DD dentro de la semana deseada (se normaliza al lunes)"),
        free_slot_min_minutes: z
          .number()
          .int()
          .min(5)
          .max(720)
          .optional()
          .default(30)
          .describe("Duración mínima en minutos para reportar bloques libres"),
      },
    },
    async ({ week_start_date, free_slot_min_minutes }) => {
      const schedule = await container.service.getWeekSchedule(
        userId,
        week_start_date,
        free_slot_min_minutes
      );
      return toTextResult(schedule);
    }
  );

  server.registerTool(
    "find_free_slots",
    {
      title: "Find Free Time Slots",
      description:
        "Busca huecos horarios libres en una fecha específica que cumplan una duración mínima dentro de una ventana horaria.",
      annotations: READ_ONLY_ANNOTATIONS,
      inputSchema: {
        date: z.string().regex(isoDateRegex).describe("Fecha objetivo YYYY-MM-DD"),
        duration_minutes: z
          .number()
          .int()
          .min(5)
          .max(1440)
          .optional()
          .default(60)
          .describe("Duración mínima requerida en minutos"),
        preferred_after: z
          .string()
          .regex(hhmmRegex)
          .optional()
          .default("07:00")
          .describe("Inicio de la ventana horaria HH:mm (default 07:00)"),
        preferred_before: z
          .string()
          .regex(hhmmRegex)
          .optional()
          .default("23:00")
          .describe("Fin de la ventana horaria HH:mm (default 23:00, 00:00 = fin de día)"),
      },
    },
    async ({ date, duration_minutes, preferred_after, preferred_before }) => {
      const slots = await container.service.findFreeSlotsForDate(
        userId,
        date,
        duration_minutes,
        preferred_after,
        preferred_before
      );
      return toTextResult({ date, durationMinutes: duration_minutes, freeSlots: slots });
    }
  );

  server.registerTool(
    "get_remains",
    {
      title: "Get Remains (Unfinished Tasks)",
      description:
        "Lista todas las tareas pendientes sin completar (no eventos) para ayudar a reprogramar pendientes en la semana.",
      annotations: READ_ONLY_ANNOTATIONS,
      inputSchema: {},
    },
    async () => {
      const remains = await container.service.getRemains(userId);
      return toTextResult({ count: remains.length, tasks: remains });
    }
  );

  server.registerTool(
    "list_spleets",
    {
      title: "List Spleets (Weekly Templates)",
      description:
        "Lista todas las plantillas semanales (Spleets) configuradas por el usuario.",
      annotations: READ_ONLY_ANNOTATIONS,
      inputSchema: {},
    },
    async () => {
      const spleets = await container.service.listSpleets(userId);
      return toTextResult({ count: spleets.length, spleets });
    }
  );

  server.registerTool(
    "get_spleet_tasks",
    {
      title: "Get Spleet Template Tasks",
      description:
        "Devuelve todos los bloques y tareas configurados dentro de una plantilla Spleet específica.",
      annotations: READ_ONLY_ANNOTATIONS,
      inputSchema: {
        header_sync_id: z.string().min(1).describe("UUID syncId del SpleetHeader"),
      },
    },
    async ({ header_sync_id }) => {
      const tasks = await container.service.getSpleetTasks(userId, header_sync_id);
      return toTextResult({ headerSyncId: header_sync_id, count: tasks.length, tasks });
    }
  );

  // --- ESCRITURA (destructiveHint: false) ---

  server.registerTool(
    "create_tasks",
    {
      title: "Create Tasks or Events",
      description:
        "Crea una o varias tareas/eventos en Weekly en un solo lote validando colisiones horarias automáticamente. Devuelve las creadas y cualquier elemento rechazado con su motivo.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        tasks: z
          .array(createTaskInputSchema)
          .min(1)
          .max(50)
          .describe("Lista de tareas o eventos a crear"),
      },
    },
    async ({ tasks }) => {
      const result = await container.service.createTasks(userId, tasks);
      return toTextResult(result);
    }
  );

  server.registerTool(
    "move_or_update_task",
    {
      title: "Move or Update Task",
      description:
        "Actualiza o reprograma una tarea/evento existente por su sync_id, validando colisiones horarias si cambia el bloque.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: updateTaskInputSchema.shape,
    },
    async (args) => {
      const result = await container.service.moveOrUpdateTask(userId, {
        syncId: args.sync_id,
        title: args.title,
        date: args.date,
        isCompleted: args.is_completed,
        isEvent: args.is_event,
        priority: args.priority,
        isImportant: args.is_important,
        importantColor: args.important_color,
        hasTimeBlock: args.has_time_block,
        startTime: args.start_time,
        endTime: args.end_time,
        reminders: args.reminders,
      });
      if (result.error) {
        return toTextResult({ error: result.error }, true);
      }
      return toTextResult({ updated: result.updated });
    }
  );

  server.registerTool(
    "batch_update_tasks",
    {
      title: "Batch Move or Update Tasks",
      description:
        "Actualiza, completa o reprograma múltiples tareas/eventos en una sola llamada validando colisiones horarias para cada una.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        updates: z
          .array(updateTaskInputSchema)
          .min(1)
          .max(50)
          .describe("Lista de actualizaciones por sync_id"),
      },
    },
    async ({ updates }) => {
      const result = await container.service.batchUpdateTasks(
        userId,
        updates.map((u) => ({
          syncId: u.sync_id,
          title: u.title,
          date: u.date,
          isCompleted: u.is_completed,
          isEvent: u.is_event,
          priority: u.priority,
          isImportant: u.is_important,
          importantColor: u.important_color,
          hasTimeBlock: u.has_time_block,
          startTime: u.start_time,
          endTime: u.end_time,
          reminders: u.reminders,
        }))
      );
      return toTextResult(result);
    }
  );

  server.registerTool(
    "save_spleet",
    {
      title: "Create or Update Spleet Template",
      description:
        "Crea una plantilla semanal (Spleet) nueva o reemplaza los bloques de una existente si se pasa header_sync_id, validando colisiones intra-día.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        header_sync_id: z
          .string()
          .min(1)
          .optional()
          .describe("Opcional: UUID de un Spleet existente para actualizarlo"),
        name: z.string().min(1).describe("Nombre del Spleet (ej. 'Semana Laboral')"),
        tasks: z
          .array(saveSpleetTaskInputSchema)
          .max(100)
          .describe("Bloques y tareas plantilla del Spleet"),
      },
    },
    async ({ header_sync_id, name, tasks }) => {
      const result = await container.service.saveSpleet(userId, {
        headerSyncId: header_sync_id,
        name,
        tasks: tasks.map((t) => ({
          title: t.title,
          dayOfWeek: t.day_of_week,
          isEvent: t.is_event,
          priority: t.priority,
          isImportant: t.is_important,
          hasTimeBlock: t.has_time_block,
          startTime: t.start_time,
          endTime: t.end_time,
        })),
      });
      return toTextResult(result);
    }
  );

  server.registerTool(
    "project_spleet",
    {
      title: "Project Spleet to Week",
      description:
        "Proyecta una plantilla Spleet sobre la semana de target_date omitiendo cualquier bloque que colisione con actividades existentes.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        header_sync_id: z.string().min(1).describe("UUID syncId del SpleetHeader"),
        target_date: z
          .string()
          .regex(isoDateRegex)
          .describe("Cualquier fecha YYYY-MM-DD dentro de la semana objetivo"),
      },
    },
    async ({ header_sync_id, target_date }) => {
      const result = await container.service.projectSpleetToWeek(
        userId,
        header_sync_id,
        target_date
      );
      return toTextResult(result);
    }
  );

  // --- BORRADO (destructiveHint: true) ---

  server.registerTool(
    "delete_task",
    {
      title: "Delete Task",
      description:
        "Elimina (soft-delete) una actividad por su sync_id para que la eliminación se propague al celular en la siguiente sincronización.",
      annotations: DESTRUCTIVE_ANNOTATIONS,
      inputSchema: {
        sync_id: z.string().min(1).describe("UUID syncId de la actividad a eliminar"),
      },
    },
    async ({ sync_id }) => {
      const deleted = await container.service.deleteTask(userId, sync_id);
      if (!deleted) {
        return toTextResult(
          { deleted: false, error: `No se encontró actividad activa con syncId "${sync_id}".` },
          true
        );
      }
      return toTextResult({ deleted: true, syncId: sync_id });
    }
  );

  server.registerTool(
    "delete_tasks",
    {
      title: "Batch Delete Tasks",
      description:
        "Elimina (soft-delete) múltiples actividades en una sola llamada para propagar los borrados al celular.",
      annotations: DESTRUCTIVE_ANNOTATIONS,
      inputSchema: {
        sync_ids: z
          .array(z.string().min(1))
          .min(1)
          .max(50)
          .describe("Lista de UUIDs syncId a eliminar"),
      },
    },
    async ({ sync_ids }) => {
      const result = await container.service.deleteTasks(userId, sync_ids);
      return toTextResult(result);
    }
  );

  return server;
}

export async function handleMcpRequest(
  request: Request,
  container: AppContainer
): Promise<Response> {
  const user = await container.auth.authenticate(request);
  if (!user) {
    return jsonResponse({ error: "Unauthorized" }, 401);
  }

  // En modo stateless (Cloudflare Workers), el servidor no mantiene streams SSE standalone.
  // Según la especificación MCP Streamable HTTP, GET/DELETE deben devolver 405 Method Not Allowed
  // para que el cliente (ej. agy) deshabilite el stream SSE y opere normalmente vía POST.
  if (request.method !== "POST") {
    return new Response(
      JSON.stringify({
        jsonrpc: "2.0",
        error: {
          code: -32000,
          message: "Method not allowed: stateless MCP server only supports POST.",
        },
        id: null,
      }),
      {
        status: 405,
        headers: {
          "Content-Type": "application/json; charset=utf-8",
          Allow: "POST, OPTIONS",
        },
      }
    );
  }

  const server = buildWeeklyMcpServer(container, user.userId);
  const transport = new WebStandardStreamableHTTPServerTransport({
    sessionIdGenerator: undefined,
    enableJsonResponse: true,
  });

  try {
    await server.connect(transport);
    return await transport.handleRequest(request);
  } finally {
    await transport.close().catch(() => {});
    await server.close().catch(() => {});
  }
}
