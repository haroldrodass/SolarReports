package dev.eychro.solarReports.model;

import java.util.UUID;

public record Report(
        int id,
        UUID reporterUuid,
        String reporterName,
        UUID reportedUuid,
        String reportedName,
        String reason,
        OffenseType offenseType,
        ReportPriority priority,
        String serverName,
        ReportStatus status,
        UUID handlerUuid,
        String handlerName,
        String closeReason,
        Long closedAt,
        long createdAt,
        long updatedAt,
        String discordMessageId,
        int commentsCount,
        int reportedCount24h
) {
    public String displayHandler() {
        return (handlerName == null || handlerName.isBlank()) ? "—" : handlerName;
    }
}
