# 🏗️ Skill: Arquitectura Hexagonal
- **Módulo Domain:** Java puro. Prohibido importar `android.*`. Solo lógica de negocio y definiciones de interfaz (Repositorios y puertos `sync/SyncGateway`, `sync/SyncAuthProvider`).
- **Módulo App:** Implementación de infraestructura (Room, Hilt, WorkManager, OkHttp, `SyncCoordinator`, Framework Android).
- **Módulo Backend (`backend/`):** TypeScript hexagonal desacoplado de Gradle (Cloudflare Workers + Neon PostgreSQL). Puertos `AuthPort` y `WeeklyStorePort` cableados en `src/container.ts` (filosofía Hot-Swap).
- **Data Flow:** UI -> ViewModel -> UseCase (Domain) -> Repository Implementation (App) -> Room <-> SyncCoordinator -> SyncGateway -> Cloudflare Worker -> Neon.
- **DI:** Hilt gestiona el grafo en Android (`di/DataModule.java`); `backend/src/container.ts` es el composition root del Worker.
