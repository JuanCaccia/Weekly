# Weekly Cloud Sync + MCP Backend

Backend hexagonal en TypeScript diseñado para correr en el **free tier de Cloudflare Workers** conectado a **Neon PostgreSQL**.

Expone dos adaptadores de entrada que comparten la misma capa de aplicación (`WeeklyService`):
- `POST /api/v1/sync`: Sincronización incremental bidireccional (Last-Write-Wins + tombstones) con la app Android **Weekly**.
- `POST /mcp`: Servidor **MCP (Streamable HTTP)** stateless con 8 herramientas para planificar semanas desde Antigravity, Gemini o Claude.
- `GET /health`: Health check público.

## Despliegue rápido (3 pasos)

### 1. Crear las tablas en Neon PostgreSQL
Abrí el SQL Editor de tu proyecto en [Neon](https://console.neon.tech) y ejecutá el contenido de [`sql/001_init.sql`](./sql/001_init.sql). El script es idempotente y ya incluye `user_id` para escalar a multi-usuario sin migraciones de esquema.

### 2. Instalar dependencias y configurar secrets en Cloudflare
```bash
cd backend
npm install
npx wrangler login

# Pegar el connection string de Neon (postgresql://...)
npx wrangler secret put DATABASE_URL

# Generar un token largo personal (ej: openssl rand -hex 32) y pegarlo
npx wrangler secret put WEEKLY_API_TOKEN
```

### 3. Desplegar el Worker
```bash
npm run deploy
```

Wrangler te devolverá una URL como `https://weekly-sync-mcp.<tu-subdominio>.workers.dev`.

Verificá que esté activo:
```bash
curl https://weekly-sync-mcp.<tu-subdominio>.workers.dev/health
```

## Conectar tu cliente MCP (Antigravity / Claude / Gemini)

Agregá el servidor MCP remoto usando la URL `/mcp` y tu token Bearer:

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

## Desarrollo local y tests

```bash
npm run typecheck
npm test
```

## Arquitectura Hot-Swap (Personal → Comercial)
- **Autenticación**: [`src/ports/authPort.ts`](./src/ports/authPort.ts) usa hoy [`SingleUserTokenAuth`](./src/adapters/auth/singleUserTokenAuth.ts). Al comercializar, solo se reemplaza en [`src/container.ts`](./src/container.ts) por un adaptador JWT/OAuth (Google Sign-In, Clerk, Auth0 o Neon Auth).
- **Base de datos**: [`src/ports/weeklyStorePort.ts`](./src/ports/weeklyStorePort.ts) está implementado por [`NeonPostgresStore`](./src/adapters/outbound/neonPostgresStore.ts) y en tests por [`InMemoryWeeklyStore`](./test/inMemoryWeeklyStore.ts).
