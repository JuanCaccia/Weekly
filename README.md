# Weekly

App Android de productividad semanal centrada en la planificación visual por bloques horarios (**time-blocking**), gestión de pendientes, plantillas de "semana ideal" (**Spleets**) y recordatorios exactos.

---

## Funcionalidades principales

- **Vista Semanal (`Semana`)**: acordeón interactivo de lunes a domingo con timeline dinámico (escala `100dp = 1 hora`), chips de tareas sin horario y **Drag & Drop** para mover actividades entre horarios, días y semanas con validación de colisiones y vista previa (*ghost*).
- **Pendientes (`Remains`)**: listado priorizado (Alta / Media / Baja) de tareas incompletas con indicador de vencimiento.
- **Spleets (`Semana Ideal`)**: creación de múltiples plantillas semanales reutilizables y proyección en lote sobre cualquier semana del calendario (detectando colisiones y permitiendo deshacer).
- **Calendario Mensual (`Progreso`)**: vista deslizable mes a mes con indicadores de prioridad por día, resaltado multicolor de eventos importantes y navegación directa al día en la vista semanal.
- **Notificaciones y Resumen Diario**:
  - Alarmas exactas vía `AlarmManager` con soporte para múltiples recordatorios previos o en fecha/hora específica, reprogramación automática al reiniciar el teléfono (`BootReceiver`) y acción rápida *"Completar"* desde la notificación.
  - Resumen diario programable mediante `WorkManager` (`DailyBriefingWorker`) con depuración periódica de tareas antiguas (> 30 días).
- **Sincronización en la Nube y Planificación por IA (MCP)**:
  - Sincronización incremental bidireccional (Last-Write-Wins + *soft-delete*) entre Room (Android) y **Neon PostgreSQL** a través de un **Cloudflare Worker** (`POST /api/v1/sync`, 2 subrequests HTTP totales por sync para operar en el free tier), configurable desde *Ajustes → Sincronización en la nube*.
  - Servidor **MCP remoto (Streamable HTTP)** en `/mcp` con **13 herramientas** anotadas (`get_planning_context`, `get_week_schedule`, `find_free_slots`, `get_remains`, `list_spleets`, `get_spleet_tasks`, `create_tasks`, `move_or_update_task`, `batch_update_tasks`, `save_spleet`, `project_spleet`, `delete_task`, `delete_tasks`) + skill operativa [`.agents/skills/weekly-planner/SKILL.md`](./.agents/skills/weekly-planner/SKILL.md) para planificar semanas desde Antigravity (`agy` / App), Gemini o Claude.
- **Temas**: Claro, Oscuro y Predeterminado del sistema (paleta Material 3 en violetas pastel).

---

## Arquitectura y Stack Técnico

### Diagrama de Arquitectura (Hot-Swap & MCP)

```mermaid
flowchart TB
    subgraph Android ["Android Client (Java 11 + Hilt)"]
        direction TB
        UI["UI / ViewModels / Workers<br/>(SyncCoordinator, SyncWorker)"]
        Domain["<b>:domain</b><br/>Modelos y Casos de Uso"]
        Ports["<b>Puertos</b><br/>Task/SpleetRepository · SyncGateway · SyncAuthProvider"]
        Room["Room Adapter<br/>(SQLite v18 · Offline-first)"]
        OkHttp["OkHttp Adapter<br/>(Hot-Swap Sync Client)"]

        UI --> Domain
        Domain --> Ports
        Ports -.-> Room
        Ports -.-> OkHttp
    end

    subgraph AI ["Clientes de IA"]
        MCPClient["Antigravity (agy) · Gemini · Claude<br/>+ Skill weekly-planner"]
    end

    subgraph Backend ["Backend Hexagonal (Cloudflare Workers · TS)"]
        direction TB
        MCPServer["MCP Server (Streamable HTTP)<br/>/mcp · 13 herramientas"]
        SyncAPI["Sync HTTP API<br/>POST /api/v1/sync"]
        AuthPort["<b>AuthPort</b><br/>(Hot-Swap: Token → Multi-user)"]
        Service["<b>WeeklyService</b><br/>Dominio TS · LWW · Colisiones"]
        StorePort["<b>WeeklyStorePort</b><br/>(Neon Batch Adapter · 2 subrequests)"]

        MCPServer --> AuthPort
        MCPServer --> Service
        SyncAPI --> AuthPort
        SyncAPI --> Service
        Service --> StorePort
    end

    Neon[("Neon PostgreSQL<br/>Esquema multi-tenant")]

    MCPClient -- "Streamable HTTP (JSON-RPC)<br/>+ Bearer Token" --> MCPServer
    OkHttp -- "HTTPS + Bearer Token<br/>(Push/Pull incremental)" --> SyncAPI
    StorePort -- "SQL over HTTP" --> Neon
```

- **Lenguaje**: Java 11 (Android, con `coreLibraryDesugaring` para `java.time` desde API 24) + TypeScript (backend Cloud Sync + MCP en `backend/`).
- **UI**: Android XML Views + Material 3 + Custom Views (`TimelineBackgroundView`, `CalendarMonthView`).
- **Arquitectura Hexagonal (Hot-Swap)** en 2 módulos Gradle + backend independiente:
  - `:domain`: modelos de dominio (`Task`, `SpleetTask`, `SpleetHeader`, `TaskReminder`, `Priority`), puertos (`TaskRepository`, `SpleetRepository`, `SyncGateway`, `SyncAuthProvider`) y casos de uso/servicios (`ProjectWeekUseCase`, `SpleetEngine`, `CollisionDetector`, `HeatmapService`, `GetRemainsUseCase`, `TimeGridUtils`).
  - `:app`: infraestructura y presentación (Room, Hilt, WorkManager, OkHttp, `SyncCoordinator`, ViewModels, Fragments, Adapters, Receivers y Views).
  - `backend/`: Worker hexagonal de Cloudflare + Neon PostgreSQL (`AuthPort`, `WeeklyStorePort`, `WeeklyService`, Sync HTTP API y MCP Server), desacoplado de Gradle para poder extraerse o escalar a multi-usuario cambiando únicamente el adaptador de autenticación.
- **Persistencia**: Room `2.6.1` (esquema v18 con índices compuestos y migraciones explícitas `MIGRATION_16_17` y `MIGRATION_17_18`, sin migración destructiva).
- **Inyección de dependencias**: Dagger Hilt `2.51.1` + `hilt-work`.
- **Concurrencia**: `ExecutorService` compartido inyectado por Hilt, consultas reactivas acotadas por ventana visible (`Transformations.switchMap`), `SyncWorker` periódico/debounced y operaciones asíncronas en diálogos y `BroadcastReceiver` (`goAsync()`).

### Estructura del proyecto

```text
Weekly/
├── .agents/skills/weekly-planner/ # Skill de IA para operar el MCP de Weekly
├── domain/                        # Lógica de negocio, modelos y contratos (puertos)
│   └── src/
│       ├── main/java/.../domain/  # Modelos, puertos de repositorio/sync y casos de uso
│       └── test/java/.../domain/  # Tests unitarios de dominio
├── app/                           # Capa Android (Room, Hilt, UI, Sync, Alarmas, Workers)
│   └── src/main/
│       ├── java/com/example/weekly/
│       │   ├── data/              # AppDatabase (v18), DAOs, Entities, Mappers, Repositories, sync/
│       │   ├── di/                # DataModule (Hilt, composición Hot-Swap)
│       │   ├── receivers/         # AlarmReceiver, BootReceiver
│       │   ├── ui/                # Fragments, Adapters, Dialogs, ViewModels, Views, Utils
│       │   └── utils/             # TaskAlarmScheduler, DailyBriefingWorker, SyncWorker, SettingsManager
│       └── res/                   # Layouts, drawables, temas y colores (day/night)
├── backend/                       # Backend Cloud Sync + MCP (Cloudflare Workers + Neon PostgreSQL)
│   ├── sql/001_init.sql           # Esquema multi-tenant idempotente para Neon
│   ├── src/                       # Dominio TS, puertos, adaptadores (Neon, Auth, Sync HTTP, MCP)
│   ├── test/                      # Tests unitarios e integración con Vitest (15 tests)
│   └── README.md                  # Guía de deploy, conexión MCP, permisos en agy e instalación de skill
└── gradle/libs.versions.toml      # Catálogo de dependencias y versiones
```

> Para desplegar el backend en Neon + Cloudflare Workers, conectar `agy` / Antigravity por MCP, configurar `/permissions` sin confirmaciones repetitivas e instalar la skill `weekly-planner`, consultá [`backend/README.md`](./backend/README.md).

---

## Requisitos previos

| Herramienta | Versión requerida |
| --- | --- |
| **Android Studio** | Ladybug / Meerkat o superior (compatible con AGP `9.1.1`) |
| **JDK (Gradle Daemon)** | **Java 21** (definido en `gradle/gradle-daemon-jvm.properties`) |
| **Android SDK** | `compileSdk = 35`, `targetSdk = 35`, `minSdk = 24` (Android 7.0+) |
| **Gradle** | `9.3.1` |

> **Nota sobre `gradle-wrapper.jar`**: el archivo `.gitignore` ignora `*.jar`, por lo que `gradle/wrapper/gradle-wrapper.jar` no está versionado en el repo. Si abrís el proyecto en **Android Studio**, el IDE gestiona Gradle automáticamente. Si compilás desde la terminal y `./gradlew` indica que falta `gradle-wrapper.jar`, ejecutá una vez:
> ```bash
> gradle wrapper --gradle-version 9.3.1
> ```
> (o usá un binario local de Gradle 9.3.1).

---

## Cómo compilar e instalar en tu celular para hacer pruebas

### Paso 1: Habilitar la depuración en el celular

1. En tu teléfono Android, abrí **Ajustes → Acerca del teléfono** (o *Información del dispositivo*).
2. Tocá **7 veces** seguidas sobre **Número de compilación** hasta ver el mensaje *"Ya sos desarrollador"*.
3. Volvé atrás y entrá en **Ajustes → Sistema → Opciones para desarrolladores** (en Samsung/Xiaomi puede aparecer directo al final de *Ajustes*).
4. Activá una de estas dos opciones:
   - **Por cable USB (más estable)**: activá **Depuración por USB**, conectá el celular a la PC con cable de datos y aceptá el cartel *"¿Permitir depuración por USB?"* (tildá *"Permitir siempre desde esta computadora"*).
   - **Sin cable / Wi-Fi (Android 11+)**: conectá PC y celular a la misma red Wi-Fi y activá **Depuración inalámbrica**.

---

### Opción A: Compilar e instalar desde Android Studio (recomendada)

1. Cloná el repositorio y cambiá a la rama que quieras probar:
   ```bash
   git clone https://github.com/JuanCaccia/Weekly.git
   cd Weekly
   git checkout refactor/performance-and-architecture
   ```
2. Abrí la carpeta `Weekly` en **Android Studio** y esperá a que finalice **Gradle Sync**.
   - Si pide JDK, seleccioná **JDK 21** en *Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JVM*.
3. Verificá que tu celular aparezca en el selector de dispositivos de la barra superior:
   - Si usás **Depuración inalámbrica**, abrí **Device Manager → Pair Devices Using Wi-Fi** y escaneá el código QR desde *Opciones para desarrolladores → Depuración inalámbrica → Vincular dispositivo con código QR*.
4. Presioná **Run ▶** (`Shift + F10` en Windows/Linux, `Ctrl + R` en macOS). Android Studio compilará el APK debug, lo instalará y abrirá la app automáticamente.

---

### Opción B: Compilar e instalar desde la terminal (CLI + ADB)

1. Verificá que tu celular sea reconocido por `adb`:
   ```bash
   adb devices
   ```
   Deberías ver tu dispositivo con estado `device` (si dice `unauthorized`, desbloqueá el celular y aceptá el diálogo de autorización USB).

   *(Opcional, por Wi-Fi sin Android Studio)*:
   ```bash
   adb pair <IP>:<PUERTO_VINCULACION>     # ingresá el código de 6 dígitos
   adb connect <IP>:<PUERTO_DEPURACION>
   ```

2. Compilá e instalá directamente en el celular conectado:
   - **Linux / macOS**:
     ```bash
     ./gradlew :app:installDebug
     ```
   - **Windows (PowerShell / CMD)**:
     ```powershell
     .\gradlew.bat :app:installDebug
     ```

3. *(Opcional)* Para abrir la app desde la terminal:
   ```bash
   adb shell am start -n com.example.weekly/.MainActivity
   ```

---

### Opción C: Generar el APK y pasarlo manualmente al celular

Si preferís instalarlo sin conectar el celular por ADB:

1. Generá el APK debug:
   ```bash
   ./gradlew :app:assembleDebug
   ```
2. Buscá el archivo generado en:
   ```text
   app/build/outputs/apk/debug/app-debug.apk
   ```
3. Copialo al celular (por USB, Drive, Telegram, etc.) o instalalo por ADB con:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
4. Si lo abrís desde el administrador de archivos del celular, habilitá *"Instalar apps de fuentes desconocidas"* cuando Android lo solicite.

---

### Solución rápida de problemas al instalar

- **`INSTALL_FAILED_UPDATE_INCOMPATIBLE`**: tenés instalada una versión anterior firmada con otra *debug keystore*. Desinstalá primero la app previa (`adb uninstall com.example.weekly`) y volvé a instalar.
- **El celular no aparece en `adb devices`**: probá cambiar el modo USB del teléfono de *"Solo carga"* a *"Transferencia de archivos (MTP)"* y verificá que el cable sea de datos (no solo de carga).
- **Error de descarga de dependencias o permisos**: revisá que `ANDROID_HOME` apunte a tu Android SDK y que tengas instalados `platforms;android-35` y `build-tools;36.0.0`.

---

## Checklist sugerido para probar en el celular

1. **Permisos**:
   - Aceptar el permiso de **Notificaciones** al iniciar (Android 13+).
   - Para alarmas puntuales en Android 12+, verificar en *Ajustes → Apps → Weekly → Alarmas y recordatorios* que esté permitido.
2. **Migración de base de datos (v16 → v17 → v18)**:
   - Si ya tenías Weekly instalada desde `main` con la misma firma debug, instalá encima y verificá que se conserven todas tus tareas, recordatorios y Spleets intactos.
3. **Timeline y Drag & Drop**:
   - Expandir días, marcar/desmarcar checkboxes repetidamente (verificar ausencia de parpadeos o estados cruzados al scrollear), arrastrar bloques entre horarios/días/semanas y probar tareas que terminen a las `00:00`.
4. **Calendario y Navegación**:
   - Deslizar varios meses en *Progreso*, tocar un día para saltar a *Semana*, y alternar entre pestañas comprobando que el estado y scroll se conserven.
5. **Creación/Edición y Spleets**:
   - Crear/editar actividades con y sin colisión horaria, proyectar un Spleet sobre una semana y probar notificaciones/acción *"Completar"*.
6. **Sincronización en la nube & MCP**:
   - En *Ajustes → Sincronización en la nube*, ingresar la URL del Worker de Cloudflare y el `WEEKLY_API_TOKEN`, activar el switch y tocar *Sincronizar ahora*.
   - Crear o mover una tarea desde un chat conectado por MCP (`/mcp`) y volver a abrir Weekly (o tocar *Sincronizar ahora*) para verificar que aparezca en el calendario con su alarma programada.

### Ver logs en tiempo real desde el celular

```bash
adb logcat -s SyncCoordinator:D TaskAlarmScheduler:D AlarmReceiver:D BootReceiver:D DailyBriefingWorker:E DayViewHolder:E TimelineBackgroundView:E
```

---

## Tests unitarios e integración

### Android (dominio + app)
```bash
./gradlew :domain:testDebugUnitTest :app:testDebugUnitTest
```

Suites incluidas:
- `CollisionDetectorTest` (solapamientos, bloques adyacentes y fin a medianoche `00:00`)
- `HeatmapServiceTest` (cálculo de densidad diaria y porcentaje de completitud)
- `ProjectWeekUseCaseTest` (proyección semanal con consulta única, colisiones intra-lote y *undo* en lote)
- `SpleetEngineTest` (proyección de plantillas `WeekTemplate` y `SpleetTask`)
- `TimeGridUtilsTest` (clamping de horarios y límites de 24h)
- `SyncModelsTest` (preservación de `syncId` en copias, reinicio en instancias proyectadas y estados de `SyncOutcome`)

### Backend Cloud Sync + MCP
```bash
cd backend
npm run typecheck
npm test
```

Suites incluidas:
- `collisionDetector.test.ts` (paridad con Java incluyendo medianoche `00:00`)
- `weeklyService.test.ts` (push/pull incremental, LWW, detección de colisiones y proyección de Spleets)
- `neonBatch.test.ts` (batching en 2 subrequests HTTP totales para Cloudflare Workers free tier y deduplicación por `syncId`)
- `httpAndMcp.test.ts` (`/health`, `/api/v1/sync` con auth Bearer, `GET /mcp -> 405` stateless y ciclo MCP completo de las 13 herramientas)
