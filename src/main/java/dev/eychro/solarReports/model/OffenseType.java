package dev.eychro.solarReports.model;

import org.bukkit.configuration.ConfigurationSection;

import java.util.List;
import java.util.Locale;

public enum OffenseType {
    CHEATING,
    TOXICITY,
    SPAM,
    GRIEFING,
    SCAMMING,
    EXPLOITING,
    OTHER;

    public static OffenseType nextFilter(OffenseType current) {
        if (current == null) return CHEATING;
        OffenseType[] vals = values();
        int next = current.ordinal() + 1;
        return next >= vals.length ? null : vals[next];
    }

    public static OffenseType fromString(String raw) {
        if (raw == null || raw.isBlank()) return OTHER;
        try {
            return valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return OTHER;
        }
    }

    public static OffenseType classify(String reason, ConfigurationSection categoriesSection) {
        if (reason == null || reason.isBlank()) return OTHER;
        String lower = reason.toLowerCase(Locale.ROOT);
        if (categoriesSection != null) {
            for (String key : categoriesSection.getKeys(false)) {
                OffenseType type = fromString(key);
                List<String> keywords = categoriesSection.getStringList(key);
                for (String kw : keywords) {
                    if (!kw.isBlank() && lower.contains(kw.toLowerCase(Locale.ROOT))) {
                        return type;
                    }
                }
            }
        }
        return OTHER;
    }
}
