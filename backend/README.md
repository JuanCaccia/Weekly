# Weekly Cloud Sync + MCP Backend

Backend hexagonal en TypeScript diseñado para correr en el **free tier de Cloudflare Workers** conectado a **Neon PostgreSQL**.

Expone dos adaptadores de entrada que comparten la misma capa de aplicación (`WeeklyService`):
- `POST /api/v1/sync`: Sincronización incremental bidireccional (Last-Write-Wins + *soft-delete*) con la app Android **Weekly**. Agrupa push y pull en **2 subrequests HTTP totales** (`jsonb_to_recordset` + `sql.transaction`) para operar sobrado dentro del límite gratuito de 50 subrequests de Cloudflare Workers.
- `POST /mcp`: Servidor **MCP remoto (Streamable HTTP)** *stateless* con **13 herramientas** anotadas (`readOnlyHint`, `destructiveHint`) para planificar semanas, gestionar pendientes y editar/proyectar Spleets desde Antigravity (`agy` / App), Claude o Gemini.
- `GET /health`: Health check público.

---

## Despliegue rápido (3 pasos)

### 1. Crear las tablas en Neon PostgreSQL
1. Entrá a [console.neon.tech](https://console.neon.tech), abrí tu proyecto y tocá **Connect** para copiar tu **Connection string** (`postgresql://...@ep-....neon.tech/neondb?sslmode=require`).
2. Abrí el **SQL Editor** de Neon y ejecutá el contenido de [`sql/001_init.sql`](./sql/001_init.sql). El script es idempotente y ya incluye `user_id` para escalar a multi-usuario sin migrar tablas.

### 2. Desplegar el Worker en Cloudflare
```bash
cd backend
npm install
npx wrangler login
npm run deploy
```

Wrangler crea el Worker `weekly-sync-mcp` y te devuelve una URL como `https://weekly-sync-mcp.<tu-subdominio>.workers.dev`.

### 3. Cargar los 2 Secrets en Cloudflare
Generá un token largo personal para proteger tu API y tu MCP:
- **Linux / macOS / Git Bash**: `openssl rand -hex 32`
- **PowerShell**: `-join ((1..32) | % { '{0:x2}' -f (Get-Random -Max 256) })`

Cargalos desde el **Dashboard de Cloudflare** (*Workers & Pages → weekly-sync-mcp → Settings → Variables and Secrets → Add*) o pasando el valor por *pipe* (evita prompts colgados en Windows/Git Bash):

```bash
printf '%s' 'postgresql://TU_CONNECTION_STRING_DE_NEON' | npx wrangler secret put DATABASE_URL
printf '%s' 'TU_WEEKLY_API_TOKEN' | npx wrangler secret put WEEKLY_API_TOKEN
```

La tabla en Cloudflare debe quedar exactamente con estas 3 entradas:

| Type | Name | Value |
| --- | --- | --- |
| **Variable** | `DEFAULT_USER_ID` | `owner` |
| **Secret** | `DATABASE_URL` | *Value encrypted* |
| **Secret** | `WEEKLY_API_TOKEN` | *Value encrypted* |

> **Nunca** pongas `DATABASE_URL` ni `WEEKLY_API_TOKEN` dentro de `wrangler.toml` ni en Git.

### Verificación rápida
```bash
# 1) Health check público
curl https://weekly-sync-mcp.<tu-subdominio>.workers.dev/health

# 2) Auth + conexión real a Neon
curl -X POST https://weekly-sync-mcp.<tu-subdominio>.workers.dev/api/v1/sync \
  -H "Authorization: Bearer TU_WEEKLY_API_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"since":0,"changes":{"tasks":[],"spleetHeaders":[],"spleetTasks":[]}}'
```

---

## Conectar con Antigravity (`agy` / App) y configurar permisos

### 1. Registrar el servidor MCP
Agregá el servidor remoto en `~/.gemini/config/mcp_config.json` (o en Antigravity App vía **Plugins → Add → Add MCP server → `+ Custom`**):

```json
{
  "mcpServers": {
    "weekly": {
      "url": "https://weekly-sync-mcp.<tu-subdominio>.workers.dev/mcp",
      "headers": {
        "Authorization": "Bearer TU_WEEKLY_API_TOKEN"
      }
    }
  }
}
```

En `agy`, ejecutá `/mcp` para verificar que `weekly` aparezca en verde (`✓ connected`).

### 2. Evitar confirmaciones por cada acción (`/permissions`)
Por defecto, Antigravity pide aprobación antes de ejecutar herramientas MCP externas. Podés habilitar una regla de permiso para tu servidor personal `weekly`:

- **En Antigravity CLI (`agy`)**:
  1. Corré `/permissions`.
  2. Presioná **`A`** (*Add Rule*) y agregá:
     - **Aprobar todo en `weekly`** (más cómodo para uso personal):
       ```text
       mcp(weekly/*)
       ```
     - **O granular** (auto-aprobar lecturas/escrituras, pedir confirmación solo para borrar):
       - Allow: `mcp(weekly/get_*)`, `mcp(weekly/find_free_slots)`, `mcp(weekly/list_spleets)`, `mcp(weekly/create_tasks)`, `mcp(weekly/move_or_update_task)`, `mcp(weekly/batch_update_tasks)`, `mcp(weekly/save_spleet)`, `mcp(weekly/project_spleet)`
       - Ask: `mcp(weekly/delete_task)`, `mcp(weekly/delete_tasks)`
- **En Antigravity App**:
  - Andá a **Settings → Permissions → Tool permissions → MCP tools** → **Allow** → `weekly/*` (y opcionalmente **Ask** para `weekly/delete_task` y `weekly/delete_tasks`).

### 3. Instalar la Skill `weekly-planner`
El repositorio incluye la skill [`.agents/skills/weekly-planner/SKILL.md`](../.agents/skills/weekly-planner/SKILL.md), que enseña al agente cómo usar el MCP de forma eficiente (1 llamada de contexto, mutaciones en lote, validación de dominio y propuesta previa).

- **Dentro de este repo**: Antigravity la descubre automáticamente desde `.agents/skills/weekly-planner/`.
- **Global (para usar Weekly desde cualquier carpeta en `agy`)**: copiá la carpeta a `~/.gemini/config/skills/`:
  ```bash
  # Linux / macOS / Git Bash
  mkdir -p ~/.gemini/config/skills
  cp -r .agents/skills/weekly-planner ~/.gemini/config/skills/weekly-planner
  ```
  ```powershell
  # Windows PowerShell
  New-Item -ItemType Directory -Force "$HOME\.gemini\config\skills" | Out-Null
  Copy-Item -Recurse -Force ".agents\skills\weekly-planner" "$HOME\.gemini\config\skills\weekly-planner"
  ```
  Después podés editar la sección **"Preferencias personales"** en `~/.gemini/config/skills/weekly-planner/SKILL.md` con tus horarios y hábitos.

---

## Herramientas MCP disponibles (13)

| Categoría | Herramienta | Descripción |
| --- | --- | --- |
| **Lectura** (`readOnlyHint: true`) | `get_planning_context` | Devuelve en 1 llamada semana completa + huecos libres + Remains + Spleets |
| **Lectura** | `get_week_schedule` | Agenda lunes-domingo con bloques libres |
| **Lectura** | `find_free_slots` | Busca huecos libres por duración y ventana horaria |
| **Lectura** | `get_remains` | Lista tareas pendientes sin completar ordenadas por prioridad |
| **Lectura** | `list_spleets` | Lista cabeceras de plantillas Spleet |
| **Lectura** | `get_spleet_tasks` | Devuelve los bloques configurados dentro de un Spleet |
| **Escritura** (`destructiveHint: false`) | `create_tasks` | Crea tareas/eventos en lote validando colisiones |
| **Escritura** | `move_or_update_task` | Reprograma o modifica una actividad |
| **Escritura** | `batch_update_tasks` | Actualiza, mueve o completa múltiples actividades en 1 llamada |
| **Escritura** | `save_spleet` | Crea o actualiza una plantilla Spleet validando colisiones |
| **Escritura** | `project_spleet` | Proyecta un Spleet sobre una semana omitiendo colisiones |
| **Borrado** (`destructiveHint: true`) | `delete_task` | Elimina (*soft-delete*) una actividad |
| **Borrado** | `delete_tasks` | Elimina (*soft-delete*) múltiples actividades en 1 query |

---

## Desarrollo local y tests

```bash
npm run typecheck
npm test
```

## Arquitectura Hot-Swap (Personal → Comercial)
- **Autenticación**: [`src/ports/authPort.ts`](./src/ports/authPort.ts) usa hoy [`SingleUserTokenAuth`](./src/adapters/auth/singleUserTokenAuth.ts). Al comercializar, solo se reemplaza en [`src/container.ts`](./src/container.ts) por un adaptador JWT/OAuth (Google Sign-In, Clerk, Auth0 o Neon Auth).
- **Base de datos**: [`src/ports/weeklyStorePort.ts`](./src/ports/weeklyStorePort.ts) está implementado por [`NeonPostgresStore`](./src/adapters/outbound/neonPostgresStore.ts) y en tests por [`InMemoryWeeklyStore`](./test/inMemoryWeeklyStore.ts).
