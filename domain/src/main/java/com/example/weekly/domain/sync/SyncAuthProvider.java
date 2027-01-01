package com.example.weekly.domain.sync;

/**
 * Puerto de autenticación para sincronización en la nube (Hot-Swap).
 * Hoy: implementado por SettingsSyncAuthProvider (URL + Bearer token personal).
 * Mañana (comercialización): reemplazable en DataModule por OAuth/JWT sin tocar la lógica de sync.
 */
public interface SyncAuthProvider {
    boolean isSyncEnabled();
    boolean isConfigured();
    String getBaseUrl();
    String getBearerToken();
}
