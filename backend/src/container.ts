import { SingleUserTokenAuth } from "./adapters/auth/singleUserTokenAuth.js";
import { NeonPostgresStore } from "./adapters/outbound/neonPostgresStore.js";
import { WeeklyService } from "./application/weeklyService.js";
import type { AuthPort } from "./ports/authPort.js";
import type { WeeklyStorePort } from "./ports/weeklyStorePort.js";

/**
 * Variables de entorno / secrets del Cloudflare Worker.
 */
export interface WorkerEnv {
  DATABASE_URL: string;
  WEEKLY_API_TOKEN: string;
  DEFAULT_USER_ID?: string;
}

export interface AppContainer {
  auth: AuthPort;
  store: WeeklyStorePort;
  service: WeeklyService;
}

/**
 * Composition Root (Hexagonal / Hot-Swap):
 * - Para cambiar de token personal a multi-usuario (JWT / Google OAuth / Clerk / Neon Auth),
 *   solo se reemplaza `SingleUserTokenAuth` aquí por un nuevo adaptador de `AuthPort`.
 * - Para cambiar de Neon PostgreSQL a otro motor, solo se reemplaza `NeonPostgresStore`.
 */
export function createContainer(env: WorkerEnv): AppContainer {
  const auth: AuthPort = new SingleUserTokenAuth(
    env.WEEKLY_API_TOKEN,
    env.DEFAULT_USER_ID || "owner"
  );
  const store: WeeklyStorePort = new NeonPostgresStore(env.DATABASE_URL);
  const service = new WeeklyService(store);
  return { auth, store, service };
}
