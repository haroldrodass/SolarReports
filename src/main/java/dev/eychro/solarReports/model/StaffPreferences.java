package dev.eychro.solarReports.model;

import java.util.UUID;

public class StaffPreferences {
    private final UUID uuid;
    private boolean notificationsEnabled;
    private String language; // null = auto-detect / default

    public StaffPreferences(UUID uuid, boolean notificationsEnabled, String language) {
        this.uuid = uuid;
        this.notificationsEnabled = notificationsEnabled;
        this.language = language;
    }

    public UUID getUuid() {
        return uuid;
    }

    public boolean isNotificationsEnabled() {
        return notificationsEnabled;
    }

    public void setNotificationsEnabled(boolean notificationsEnabled) {
        this.notificationsEnabled = notificationsEnabled;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }
}
