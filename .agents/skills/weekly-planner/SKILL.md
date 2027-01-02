---
name: weekly-planner
description: >-
  Use this skill whenever the user asks to plan, review, organize, or modify
  their Weekly schedule, tasks, events, unfinished backlog (Remains), free time
  slots, or weekly templates (Spleets) using the `weekly` MCP server.
---

# Weekly Planner (MCP Workflow)

Guía operativa para planificar y administrar la agenda de **Weekly** a través del servidor MCP `weekly` con la menor cantidad posible de llamadas y respetando todas las reglas del dominio.

> Referencia completa de parámetros y esquemas de las 13 herramientas: [references/mcp-tools.md](./references/mcp-tools.md).

---

## 1. Reglas de oro al operar el MCP

1. **Una sola lectura para contexto**: cuando el usuario pida revisar o planificar una semana, llamá a `get_planning_context(week_start_date)` en lugar de encadenar `get_week_schedule` + `get_remains` + `list_spleets`.
2. **Siempre agrupar mutaciones en lote**:
   - Varias tareas/eventos nuevos → **1 sola llamada** a `create_tasks`.
   - Mover, reprogramar o completar varias actividades → **1 sola llamada** a `batch_update_tasks`.
   - Eliminar varias actividades → **1 sola llamada** a `delete_tasks`.
3. **Proponer antes de escribir en planificaciones abiertas**:
   - Si el usuario pide *"planificame la semana"*, *"acomodá mis Remains"* o *"reorganizá el miércoles"*, mostrá primero una tabla breve con la propuesta (día, horario, título, tipo/prioridad) y aplicá los cambios recién cuando confirme.
   - Si el usuario da una orden directa e inequívoca (*"agregá Dentista el martes de 15:00 a 16:00"*, *"marcá como completada X"*, *"borrá Y"*), ejecutala directamente sin preguntar dos veces (salvo que haya colisión horaria o ambigüedad).
4. **Cero solapamientos y fin a medianoche**:
   - Los bloques horarios en un mismo día no pueden superponerse; los bloques adyacentes (`09:00-10:00` y `10:00-11:00`) son válidos.
   - Para bloques que terminan al cierre del día (24:00), usar siempre `"endTime": "00:00"`.
5. **Tareas vs. Eventos (regla de dominio Weekly)**:
   - **Tarea** (`isEvent: false`): tiene `priority` (`"HIGH"`, `"MEDIUM"` o `"LOW"`), `isImportant: false`, `importantColor: null`. Puede tener o no bloque horario (`hasTimeBlock`).
   - **Evento** (`isEvent: true`): `priority: null`. Solo los eventos pueden tener `isImportant: true` con `importantColor` (`"lavender"`, `"rose"`, `"amber"`, `"emerald"`, `"sky"` o `"coral"`).
   - **Recordatorios**: si el usuario pide aviso previo, incluir `reminders: [{ minutesBefore: 15, dayOfWeek: null, specificTime: null, specificDate: null }]`.

---

## 2. Flujos principales

### A. Planificar una semana desde cero o acomodar Remains
1. Determiná la fecha `YYYY-MM-DD` de la semana objetivo (si el usuario dice "esta semana" o "la semana que viene", calculá la fecha exacta respecto al día actual).
2. Llamá a `get_planning_context(week_start_date)`.
3. Si el usuario quiere partir de una plantilla Spleet, inspeccioná su contenido con `get_spleet_tasks(header_sync_id)` antes de proyectarla con `project_spleet(header_sync_id, target_date)`.
4. Ubicá los `remains` de prioridad `HIGH` primero en los `freeSlots` disponibles respetando las preferencias del usuario (Sección 3).
5. Presentá el plan en una tabla limpia por día y, tras aprobación, ejecutá en **un solo lote** `create_tasks` y/o `batch_update_tasks`.
6. Reportá siempre tanto los elementos creados/actualizados como cualquier elemento en `rejected` o `skippedCollisions`.

### B. Buscar un hueco puntual y agendar
1. Llamá a `find_free_slots(date, duration_minutes, preferred_after, preferred_before)`.
2. Elegí el mejor slot o ofrecé 2-3 opciones al usuario y creá con `create_tasks`.

### C. Crear o editar un Spleet (plantilla reutilizable)
1. Si querés modificar uno existente, leé primero `list_spleets()` y `get_spleet_tasks(header_sync_id)`.
2. Armá los bloques usando `day_of_week` ISO (`1` = Lunes ... `7` = Domingo) y guardá atómicamente con `save_spleet(name, tasks, header_sync_id?)`.

### D. Limpiar / completar tareas
- Al completar tareas del backlog, usá `batch_update_tasks` con `is_completed: true`.
- Al eliminar, confirmá qué `sync_id`s coinciden y usá `delete_task` o `delete_tasks` (hacen *soft-delete* para que se borren también en el celular al sincronizar).

---

## 3. Preferencias personales del usuario (personalizable)

> Editá esta sección en tu copia global (`~/.gemini/config/skills/weekly-planner/SKILL.md`) para que el asistente respete tu rutina sin que tengas que repetirla en cada chat.

- **Ventana habitual de planificación**: `08:00` a `22:00` (salvo que el usuario pida otro horario).
- **Bloques de foco**: preferir bloques de `60` a `90` minutos con al menos `15` minutos de margen entre bloques exigentes.
- **Idioma de títulos y respuestas**: español conciso.
- **Verificación post-acción**: después de crear, mover o borrar actividades, resumir brevemente qué cambió (título, día y horario) para que el usuario sepa exactamente qué va a aparecer en Weekly en su celular.
