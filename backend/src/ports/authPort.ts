export interface AuthenticatedUser {
  userId: string;
}

/**
 * Puerto de autenticación (Hot-Swap):
 * - Hoy: SingleUserTokenAuth (token personal en Cloudflare Secret).
 * - Mañana (comercialización): JwtAuthAdapter (Google Sign-In / Clerk / Auth0 / Neon Auth)
 *   sin tocar dominio, casos de uso, SQL ni tools MCP.
 */
export interface AuthPort {
  authenticate(request: Request): Promise<AuthenticatedUser | null>;
}
