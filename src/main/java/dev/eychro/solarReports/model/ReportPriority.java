package dev.eychro.solarReports.model;

public enum ReportPriority {
    LOW(1),
    NORMAL(2),
    HIGH(3),
    URGENT(4);

    private final int weight;

    ReportPriority(int weight) {
        this.weight = weight;
    }

    public int getWeight() {
        return weight;
    }

    public ReportPriority next() {
        ReportPriority[] vals = values();
        return vals[(this.ordinal() + 1) % vals.length];
    }

    public static ReportPriority max(ReportPriority a, ReportPriority b) {
        return a.weight >= b.weight ? a : b;
    }

    public static ReportPriority fromCount(int count24h, int highThreshold, int urgentThreshold) {
        if (count24h >= urgentThreshold) {
            return URGENT;
        }
        if (count24h >= highThreshold) {
            return HIGH;
        }
        return NORMAL;
    }

    public static ReportPriority fromString(String raw) {
        if (raw == null || raw.isBlank()) return NORMAL;
        try {
            return valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException e) {
            return NORMAL;
        }
    }
}
