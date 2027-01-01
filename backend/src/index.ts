import { handleMcpRequest } from "./adapters/inbound/mcpRouter.js";
import { handleHealth, handleSyncRequest, jsonResponse } from "./adapters/inbound/syncHttpRouter.js";
import { createContainer, type AppContainer, type WorkerEnv } from "./container.js";

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS",
  "Access-Control-Allow-Headers": "Authorization, Content-Type, Accept, Mcp-Session-Id",
};

function withCors(response: Response): Response {
  const headers = new Headers(response.headers);
  for (const [key, value] of Object.entries(CORS_HEADERS)) {
    if (!headers.has(key)) {
      headers.set(key, value);
    }
  }
  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers,
  });
}

/**
 * Router principal desacoplado de Cloudflare Env para facilitar testing end-to-end
 * con repositorios en memoria.
 */
export async function handleWorkerRequest(
  request: Request,
  container: AppContainer
): Promise<Response> {
  if (request.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: CORS_HEADERS });
  }

  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";

  try {
    if (path === "/health" && request.method === "GET") {
      return withCors(await handleHealth());
    }

    if (path === "/api/v1/sync") {
      return withCors(await handleSyncRequest(request, container));
    }

    if (path === "/mcp") {
      return withCors(await handleMcpRequest(request, container));
    }

    return withCors(jsonResponse({ error: "Not Found" }, 404));
  } catch (error) {
    console.error("Unhandled worker error:", error);
    return withCors(
      jsonResponse(
        {
          error: "Internal Server Error",
          message: error instanceof Error ? error.message : String(error),
        },
        500
      )
    );
  }
}

export default {
  async fetch(request: Request, env: WorkerEnv): Promise<Response> {
    const container = createContainer(env);
    return handleWorkerRequest(request, container);
  },
};
