package dev.eychro.solarReports.model;

public enum ReportStatus {
    OPEN(0x55FF55),
    WAITING(0xFFAA00),
    IN_PROGRESS(0xFFFF55),
    DONE(0x00AA00),
    ARCHIVED(0x888888);

    private final int discordColor;

    ReportStatus(int discordColor) {
        this.discordColor = discordColor;
    }

    public int getDiscordColor() {
        return discordColor;
    }

    public ReportStatus next() {
        ReportStatus[] vals = values();
        return vals[(this.ordinal() + 1) % vals.length];
    }

    public static ReportStatus fromString(String raw) {
        if (raw == null) return OPEN;
        try {
            return valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException e) {
            return OPEN;
        }
    }
}
