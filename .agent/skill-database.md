# 💾 Skill: Base de Datos & Persistencia
- **Room:** Versión 2.6.1, esquema **v18** con migraciones explícitas no destructivas (`MIGRATION_16_17`, `MIGRATION_17_18`). Usar `exportSchema = false` por ahora.
- **Sync & Soft-Delete:** `tasks`, `spleet_headers` y `spleet_tasks` usan `syncId` (UUID), `updatedAt`, `deletedAt` y `dirty`. Todas las queries activas filtran `deletedAt IS NULL`; los borrados hacen *soft-delete* para propagar tombstones a Neon.
- **Neon PostgreSQL (`backend/`):** Esquema multi-tenant (`user_id`, `sync_id`) en `backend/sql/001_init.sql`. Agrupar push/pull en `sql.transaction` + `jsonb_to_recordset` para mantenerse bajo el límite de 50 subrequests de Cloudflare Workers free tier.
- **Conversores:** `java.time.LocalDateTime` se almacena como String ISO.
- **Threading:** Todas las operaciones de escritura deben ejecutarse en un hilo secundario vía `ExecutorService` o `WorkManager`.
- **Integridad:** Validar colisiones con `CollisionDetector` antes de cada `INSERT` o `UPDATE` de actividades con hora.
