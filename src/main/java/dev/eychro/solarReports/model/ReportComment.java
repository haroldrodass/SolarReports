package dev.eychro.solarReports.model;

import java.util.UUID;

public record ReportComment(
        int id,
        int reportId,
        UUID authorUuid,
        String authorName,
        String content,
        long createdAt
) {}
