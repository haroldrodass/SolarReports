package dev.eychro.solarReports.model;

import java.util.List;
import java.util.UUID;

public record ReportedPlayerSummary(
        UUID reportedUuid,
        String reportedName,
        int reportsLast24h,
        int openReports,
        int totalReports,
        ReportPriority highestPriority,
        String lastServer,
        long lastReportAt,
        Report latestReport,
        List<String> recentReasons
) {}
