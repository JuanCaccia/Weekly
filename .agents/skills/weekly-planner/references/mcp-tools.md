# Weekly MCP — Referencia de Herramientas (13 tools)

Todas las fechas usan formato ISO `YYYY-MM-DD` y las horas `HH:mm` (24h). `"00:00"` como `endTime` representa las `24:00` (fin del día).

## Herramientas de lectura (`readOnlyHint: true`)

| Herramienta | Parámetros | Qué devuelve |
| --- | --- | --- |
| `get_planning_context` | `week_start_date`, `free_slot_min_minutes?` (default `30`) | **Recomendada para iniciar**: semana completa (lunes a domingo + `freeSlots`), `remains` activos y listado de `spleets` en 1 sola llamada. |
| `get_week_schedule` | `week_start_date`, `free_slot_min_minutes?` (default `30`) | Agenda lunes-domingo con tareas, eventos y huecos libres por día. |
| `find_free_slots` | `date`, `duration_minutes?` (`60`), `preferred_after?` (`07:00`), `preferred_before?` (`23:00`) | Lista de huecos libres `{ startTime, endTime, durationMinutes }` en la fecha indicada. |
| `get_remains` | *(ninguno)* | Tareas incompletas (no eventos) ordenadas por prioridad (`HIGH` → `MEDIUM` → `LOW`). |
| `list_spleets` | *(ninguno)* | Cabeceras (`syncId`, `name`) de las plantillas semanales Spleet. |
| `get_spleet_tasks` | `header_sync_id` | Todos los bloques configurados dentro de un Spleet (`dayOfWeek` 1..7). |

## Herramientas de escritura (`destructiveHint: false`)

| Herramienta | Parámetros | Qué hace |
| --- | --- | --- |
| `create_tasks` | `tasks[]` (1..50) | Crea tareas/eventos en lote validando colisiones contra la DB y entre sí. Devuelve `{ created, rejected }`. |
| `move_or_update_task` | `sync_id`, `title?`, `date?`, `is_completed?`, `is_event?`, `priority?`, `is_important?`, `important_color?`, `has_time_block?`, `start_time?`, `end_time?`, `reminders?` | Modifica o reprograma una actividad validando colisiones. |
| `batch_update_tasks` | `updates[]` (1..50, mismo esquema que `move_or_update_task`) | Actualiza, mueve o marca completadas múltiples actividades en una sola llamada. Devuelve `{ updated, rejected }`. |
| `save_spleet` | `name`, `tasks[]` (0..100), `header_sync_id?` | Crea un Spleet nuevo o reemplaza los bloques de uno existente validando colisiones intra-día. |
| `project_spleet` | `header_sync_id`, `target_date` | Proyecta todos los bloques del Spleet sobre la semana de `target_date` omitiendo colisiones. Devuelve `{ savedTasks, skippedCollisions }`. |

## Herramientas destructivas (`destructiveHint: true`)

| Herramienta | Parámetros | Qué hace |
| --- | --- | --- |
| `delete_task` | `sync_id` | Marca una actividad con `deleted_at` (soft-delete) para propagar el borrado al celular. |
| `delete_tasks` | `sync_ids[]` (1..50) | Elimina en lote (soft-delete en 1 query SQL). Devuelve `{ deletedSyncIds, notFoundSyncIds }`. |

## Ejemplo de objeto para `create_tasks`

```json
{
  "title": "Estudiar Sistemas Distribuidos",
  "date": "2027-01-05",
  "isEvent": false,
  "priority": "HIGH",
  "hasTimeBlock": true,
  "startTime": "18:00",
  "endTime": "19:30",
  "reminders": [
    {
      "minutesBefore": 15,
      "dayOfWeek": null,
      "specificTime": null,
      "specificDate": null
    }
  ]
}
```

## Colores válidos para eventos importantes (`isEvent: true`, `isImportant: true`)
`lavender`, `rose`, `amber`, `emerald`, `sky`, `coral`.
