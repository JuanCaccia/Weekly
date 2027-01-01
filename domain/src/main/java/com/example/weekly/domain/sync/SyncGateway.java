package com.example.weekly.domain.sync;

import java.io.IOException;

/**
 * Puerto de transporte remoto para sincronización (Hexagonal / Hot-Swap).
 * Implementado en :app por HttpSyncGateway (OkHttp -> Cloudflare Worker -> Neon).
 */
public interface SyncGateway {
    SyncModels.SyncResponse sync(SyncModels.SyncRequest request) throws IOException;
}
