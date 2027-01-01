import type { AuthenticatedUser, AuthPort } from "../../ports/authPort.js";

/**
 * Adaptador de autenticación para uso personal (1 token Bearer -> userId fijo).
 * Usa comparación en tiempo constante para evitar timing attacks.
 * Reemplazable en container.ts por un adaptador JWT/OAuth al comercializar.
 */
export class SingleUserTokenAuth implements AuthPort {
  private readonly expectedToken: string;

  constructor(
    expectedToken: string,
    private readonly defaultUserId = "owner"
  ) {
    this.expectedToken = (expectedToken ?? "").trim();
  }

  async authenticate(request: Request): Promise<AuthenticatedUser | null> {
    if (!this.expectedToken) {
      return null;
    }

    const authHeader = request.headers.get("Authorization");
    if (!authHeader || !authHeader.startsWith("Bearer ")) {
      return null;
    }

    const provided = authHeader.slice("Bearer ".length).trim();
    if (!constantTimeEquals(provided, this.expectedToken)) {
      return null;
    }

    return { userId: this.defaultUserId };
  }
}

function constantTimeEquals(a: string, b: string): boolean {
  const enc = new TextEncoder();
  const bufA = enc.encode(a);
  const bufB = enc.encode(b);
  if (bufA.length !== bufB.length) {
    return false;
  }
  let diff = 0;
  for (let i = 0; i < bufA.length; i++) {
    diff |= bufA[i] ^ bufB[i];
  }
  return diff === 0;
}
