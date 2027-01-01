package com.example.weekly.data.sync;

import com.example.weekly.domain.sync.SyncAuthProvider;
import com.example.weekly.utils.SettingsManager;

import javax.inject.Inject;
import javax.inject.Singleton;

/**
 * Adaptador de autenticación personal (URL + Bearer Token guardado en SettingsManager).
 * Reemplazable en DataModule por un adaptador OAuth/JWT al comercializar.
 */
@Singleton
public class SettingsSyncAuthProvider implements SyncAuthProvider {

    private final SettingsManager settingsManager;

    @Inject
    public SettingsSyncAuthProvider(SettingsManager settingsManager) {
        this.settingsManager = settingsManager;
    }

    @Override
    public boolean isSyncEnabled() {
        return settingsManager.isSyncEnabled();
    }

    @Override
    public boolean isConfigured() {
        String url = getBaseUrl();
        String token = getBearerToken();
        return url != null && !url.isEmpty()
                && (url.startsWith("https://") || url.startsWith("http://"))
                && token != null && !token.isEmpty();
    }

    @Override
    public String getBaseUrl() {
        return settingsManager.getSyncBaseUrl();
    }

    @Override
    public String getBearerToken() {
        return settingsManager.getSyncApiToken();
    }
}
