package dev.eychro.solarReports.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.eychro.solarReports.SolarReports;
import dev.eychro.solarReports.model.*;

import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class StorageManager {

    private static final long TWENTY_FOUR_HOURS_MS = 24L * 60L * 60L * 1000L;

    private final SolarReports plugin;
    private final ExecutorService executor;
    private HikariDataSource dataSource;
    private boolean mysql;

    public StorageManager(SolarReports plugin) {
        this.plugin = plugin;
        this.executor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "SolarReports-DB");
            t.setDaemon(true);
            return t;
        });
    }

    public void init() throws SQLException {
        String type = plugin.getConfig().getString("storage.type", "SQLITE").toUpperCase(Locale.ROOT);
        HikariConfig config = new HikariConfig();
        config.setPoolName("SolarReports-Pool");

        if ("MYSQL".equals(type)) {
            this.mysql = true;
            String host = plugin.getConfig().getString("storage.mysql.host", "localhost");
            int port = plugin.getConfig().getInt("storage.mysql.port", 3306);
            String database = plugin.getConfig().getString("storage.mysql.database", "solarreports");
            String username = plugin.getConfig().getString("storage.mysql.username", "root");
            String password = plugin.getConfig().getString("storage.mysql.password", "");
            boolean useSsl = plugin.getConfig().getBoolean("storage.mysql.use-ssl", false);
            int poolSize = plugin.getConfig().getInt("storage.mysql.pool-size", 10);

            config.setJdbcUrl("jdbc:mysql://" + host + ":" + port + "/" + database
                    + "?useSSL=" + useSsl + "&autoReconnect=true&useUnicode=true&characterEncoding=UTF-8");
            config.setUsername(username);
            config.setPassword(password);
            config.setMaximumPoolSize(Math.max(2, poolSize));
            config.addDataSourceProperty("cachePrepStmts", "true");
            config.addDataSourceProperty("prepStmtCacheSize", "250");
            config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
        } else {
            this.mysql = false;
            if (!plugin.getDataFolder().exists()) {
                plugin.getDataFolder().mkdirs();
            }
            File dbFile = new File(plugin.getDataFolder(),
                    plugin.getConfig().getString("storage.sqlite-file", "reports.db"));
            config.setJdbcUrl("jdbc:sqlite:" + dbFile.getAbsolutePath());
            config.setDriverClassName("org.sqlite.JDBC");
            config.setMaximumPoolSize(1);
            config.setConnectionTestQuery("SELECT 1");
        }

        this.dataSource = new HikariDataSource(config);
        createTables();
    }

    private void createTables() throws SQLException {
        String autoInc = mysql ? "INT NOT NULL AUTO_INCREMENT PRIMARY KEY" : "INTEGER PRIMARY KEY AUTOINCREMENT";
        String createReports = """
                CREATE TABLE IF NOT EXISTS sr_reports (
                    id %s,
                    reporter_uuid VARCHAR(36) NOT NULL,
                    reporter_name VARCHAR(32) NOT NULL,
                    reported_uuid VARCHAR(36) NOT NULL,
                    reported_name VARCHAR(32) NOT NULL,
                    reason VARCHAR(255) NOT NULL,
                    offense_type VARCHAR(32) NOT NULL DEFAULT 'OTHER',
                    priority VARCHAR(16) NOT NULL DEFAULT 'NORMAL',
                    server_name VARCHAR(64) NOT NULL,
                    status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
                    handler_uuid VARCHAR(36),
                    handler_name VARCHAR(32),
                    close_reason VARCHAR(255),
                    closed_at BIGINT,
                    created_at BIGINT NOT NULL,
                    updated_at BIGINT NOT NULL,
                    discord_message_id VARCHAR(32)
                )
                """.formatted(autoInc);

        String createComments = """
                CREATE TABLE IF NOT EXISTS sr_comments (
                    id %s,
                    report_id INT NOT NULL,
                    author_uuid VARCHAR(36) NOT NULL,
                    author_name VARCHAR(32) NOT NULL,
                    content VARCHAR(512) NOT NULL,
                    created_at BIGINT NOT NULL
                )
                """.formatted(autoInc);

        String createPrefs = """
                CREATE TABLE IF NOT EXISTS sr_staff_prefs (
                    uuid VARCHAR(36) PRIMARY KEY,
                    notifications_enabled BOOLEAN NOT NULL DEFAULT TRUE,
                    language VARCHAR(8)
                )
                """;

        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            st.executeUpdate(createReports);
            st.executeUpdate(createComments);
            st.executeUpdate(createPrefs);

            // Safe column migrations for existing databases
            executeSafe(st, "ALTER TABLE sr_reports ADD COLUMN offense_type VARCHAR(32) NOT NULL DEFAULT 'OTHER'");
            executeSafe(st, "ALTER TABLE sr_reports ADD COLUMN priority VARCHAR(16) NOT NULL DEFAULT 'NORMAL'");
            executeSafe(st, "ALTER TABLE sr_reports ADD COLUMN close_reason VARCHAR(255)");
            executeSafe(st, "ALTER TABLE sr_reports ADD COLUMN closed_at BIGINT");

            executeSafe(st, "CREATE INDEX idx_sr_reported_created ON sr_reports (reported_uuid, created_at)");
            executeSafe(st, "CREATE INDEX idx_sr_status ON sr_reports (status)");
            executeSafe(st, "CREATE INDEX idx_sr_offense ON sr_reports (offense_type)");
            executeSafe(st, "CREATE INDEX idx_sr_comments_report ON sr_comments (report_id)");
        }
    }

    private void executeSafe(Statement st, String sql) {
        try {
            st.executeUpdate(sql);
        } catch (SQLException ignored) {
            // Already exists
        }
    }

    public void shutdown() {
        executor.shutdown();
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }

    public CompletableFuture<Report> createReport(UUID reporterUuid, String reporterName,
                                                  UUID reportedUuid, String reportedName,
                                                  String reason, OffenseType offenseType,
                                                  ReportPriority basePriority, String serverName) {
        return CompletableFuture.supplyAsync(() -> {
            long now = System.currentTimeMillis();
            try (Connection conn = dataSource.getConnection()) {
                // Compute 24h count (+1 for this new report) and auto-escalate if enabled
                int count24h = countReportsLast24hSync(conn, reportedUuid, now) + 1;
                ReportPriority finalPriority = basePriority;
                if (plugin.isFeatureEnabled("priorities")
                        && plugin.getConfig().getBoolean("reports.escalation.enabled", true)) {
                    ReportPriority escalated = plugin.computeEscalatedPriority(count24h);
                    finalPriority = ReportPriority.max(basePriority, escalated);
                }

                String sql = """
                        INSERT INTO sr_reports
                        (reporter_uuid, reporter_name, reported_uuid, reported_name, reason, offense_type, priority, server_name, status, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'OPEN', ?, ?)
                        """;
                try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, reporterUuid.toString());
                    ps.setString(2, reporterName);
                    ps.setString(3, reportedUuid.toString());
                    ps.setString(4, reportedName);
                    ps.setString(5, reason);
                    ps.setString(6, offenseType.name());
                    ps.setString(7, finalPriority.name());
                    ps.setString(8, serverName);
                    ps.setLong(9, now);
                    ps.setLong(10, now);
                    ps.executeUpdate();

                    int id = -1;
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (keys.next()) {
                            id = keys.getInt(1);
                        }
                    }
                    return new Report(id, reporterUuid, reporterName, reportedUuid, reportedName,
                            reason, offenseType, finalPriority, serverName, ReportStatus.OPEN,
                            null, null, null, null, now, now, null, 0, count24h);
                }
            } catch (SQLException e) {
                throw new RuntimeException("Failed to create report", e);
            }
        }, executor);
    }

    public CompletableFuture<Optional<Report>> getReport(int id) {
        return CompletableFuture.supplyAsync(() -> {
            long cutoff = System.currentTimeMillis() - TWENTY_FOUR_HOURS_MS;
            String sql = """
                    SELECT r.*,
                           (SELECT COUNT(*) FROM sr_comments c WHERE c.report_id = r.id) AS comments_count,
                           (SELECT COUNT(*) FROM sr_reports r2 WHERE r2.reported_uuid = r.reported_uuid AND r2.created_at >= ?) AS count_24h
                    FROM sr_reports r
                    WHERE r.id = ?
                    """;
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setLong(1, cutoff);
                ps.setInt(2, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapReport(rs));
                    }
                }
                return Optional.empty();
            } catch (SQLException e) {
                throw new RuntimeException("Failed to fetch report #" + id, e);
            }
        }, executor);
    }

    public CompletableFuture<List<Report>> getReports(QueueFilter queueFilter, OffenseType offenseFilter, SortMode sortMode) {
        return CompletableFuture.supplyAsync(() -> {
            long cutoff = System.currentTimeMillis() - TWENTY_FOUR_HOURS_MS;
            StringBuilder sql = new StringBuilder("""
                    SELECT r.*,
                           (SELECT COUNT(*) FROM sr_comments c WHERE c.report_id = r.id) AS comments_count,
                           (SELECT COUNT(*) FROM sr_reports r2 WHERE r2.reported_uuid = r.reported_uuid AND r2.created_at >= ?) AS count_24h
                    FROM sr_reports r
                    WHERE 1=1
                    """);

            List<Object> params = new ArrayList<>();
            params.add(cutoff);

            if (queueFilter != null && queueFilter != QueueFilter.ALL) {
                if (queueFilter == QueueFilter.QUEUE) {
                    sql.append(" AND r.status IN ('OPEN', 'WAITING', 'IN_PROGRESS') ");
                } else {
                    sql.append(" AND r.status = ? ");
                    params.add(queueFilter.name());
                }
            }

            if (offenseFilter != null) {
                sql.append(" AND r.offense_type = ? ");
                params.add(offenseFilter.name());
            }

            sql.append(switch (sortMode) {
                case OLDEST -> " ORDER BY r.created_at ASC ";
                case MOST_24H -> " ORDER BY count_24h DESC, r.created_at DESC ";
                case PRIORITY -> """
                         ORDER BY CASE r.priority
                            WHEN 'URGENT' THEN 4
                            WHEN 'HIGH' THEN 3
                            WHEN 'NORMAL' THEN 2
                            WHEN 'LOW' THEN 1
                            ELSE 0
                         END DESC, r.created_at DESC
                        """;
                case NEWEST -> " ORDER BY r.created_at DESC ";
            });
            sql.append(" LIMIT 500 ");

            List<Report> list = new ArrayList<>();
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                for (int i = 0; i < params.size(); i++) {
                    Object p = params.get(i);
                    if (p instanceof Long l) ps.setLong(i + 1, l);
                    else ps.setString(i + 1, p.toString());
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        list.add(mapReport(rs));
                    }
                }
                return list;
            } catch (SQLException e) {
                throw new RuntimeException("Failed to list reports", e);
            }
        }, executor);
    }

    public CompletableFuture<List<Report>> getReportsForPlayer(UUID reportedUuid) {
        return CompletableFuture.supplyAsync(() -> {
            long cutoff = System.currentTimeMillis() - TWENTY_FOUR_HOURS_MS;
            String sql = """
                    SELECT r.*,
                           (SELECT COUNT(*) FROM sr_comments c WHERE c.report_id = r.id) AS comments_count,
                           (SELECT COUNT(*) FROM sr_reports r2 WHERE r2.reported_uuid = r.reported_uuid AND r2.created_at >= ?) AS count_24h
                    FROM sr_reports r
                    WHERE r.reported_uuid = ?
                    ORDER BY r.created_at DESC
                    LIMIT 250
                    """;
            List<Report> list = new ArrayList<>();
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setLong(1, cutoff);
                ps.setString(2, reportedUuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        list.add(mapReport(rs));
                    }
                }
                return list;
            } catch (SQLException e) {
                throw new RuntimeException("Failed to fetch player reports", e);
            }
        }, executor);
    }

    public CompletableFuture<List<ReportedPlayerSummary>> getReportedPlayerSummaries(QueueFilter queueFilter,
                                                                                     OffenseType offenseFilter,
                                                                                     SortMode sortMode) {
        return getReports(queueFilter, offenseFilter, SortMode.NEWEST).thenApply(reports -> {
            long cutoff = System.currentTimeMillis() - TWENTY_FOUR_HOURS_MS;
            Map<UUID, List<Report>> grouped = new LinkedHashMap<>();
            for (Report r : reports) {
                grouped.computeIfAbsent(r.reportedUuid(), k -> new ArrayList<>()).add(r);
            }

            List<ReportedPlayerSummary> summaries = new ArrayList<>(grouped.size());
            for (Map.Entry<UUID, List<Report>> entry : grouped.entrySet()) {
                List<Report> playerReports = entry.getValue();
                Report latest = playerReports.getFirst();
                int count24h = latest.reportedCount24h();
                int openCount = 0;
                ReportPriority highest = ReportPriority.LOW;
                LinkedHashSet<String> reasonSet = new LinkedHashSet<>();
                for (Report r : playerReports) {
                    if (r.status() == ReportStatus.OPEN || r.status() == ReportStatus.WAITING || r.status() == ReportStatus.IN_PROGRESS) {
                        openCount++;
                    }
                    highest = ReportPriority.max(highest, r.priority());
                    if (reasonSet.size() < 4) {
                        reasonSet.add(r.reason());
                    }
                }
                int local24h = (int) playerReports.stream().filter(r -> r.createdAt() >= cutoff).count();
                int final24h = Math.max(count24h, local24h);

                summaries.add(new ReportedPlayerSummary(
                        entry.getKey(),
                        latest.reportedName(),
                        final24h,
                        openCount,
                        playerReports.size(),
                        highest,
                        latest.serverName(),
                        latest.createdAt(),
                        latest,
                        new ArrayList<>(reasonSet)
                ));
            }

            switch (sortMode) {
                case OLDEST -> summaries.sort(Comparator.comparingLong(ReportedPlayerSummary::lastReportAt));
                case PRIORITY -> summaries.sort(Comparator.comparingInt((ReportedPlayerSummary s) -> s.highestPriority().getWeight()).reversed()
                        .thenComparing(Comparator.comparingLong(ReportedPlayerSummary::lastReportAt).reversed()));
                case MOST_24H -> summaries.sort(Comparator.comparingInt(ReportedPlayerSummary::reportsLast24h).reversed()
                        .thenComparing(Comparator.comparingLong(ReportedPlayerSummary::lastReportAt).reversed()));
                case NEWEST -> summaries.sort(Comparator.comparingLong(ReportedPlayerSummary::lastReportAt).reversed());
            }
            return summaries;
        });
    }

    public CompletableFuture<Optional<ReportedPlayerSummary>> getPlayerSummaryByName(String playerName) {
        return CompletableFuture.supplyAsync(() -> {
            String sql = "SELECT reported_uuid FROM sr_reports WHERE LOWER(reported_name) = LOWER(?) ORDER BY created_at DESC LIMIT 1";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, playerName);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(UUID.fromString(rs.getString("reported_uuid")));
                    }
                }
                return Optional.<UUID>empty();
            } catch (SQLException e) {
                throw new RuntimeException("Failed to resolve reported player by name", e);
            }
        }, executor).thenCompose(optUuid -> {
            if (optUuid.isEmpty()) {
                return CompletableFuture.completedFuture(Optional.empty());
            }
            return getPlayerSummary(optUuid.get());
        });
    }

    public CompletableFuture<Optional<ReportedPlayerSummary>> getPlayerSummary(UUID reportedUuid) {
        return getReportsForPlayer(reportedUuid).thenApply(reports -> {
            if (reports.isEmpty()) return Optional.empty();
            Report latest = reports.getFirst();
            int openCount = 0;
            ReportPriority highest = ReportPriority.LOW;
            LinkedHashSet<String> reasons = new LinkedHashSet<>();
            for (Report r : reports) {
                if (r.status() == ReportStatus.OPEN || r.status() == ReportStatus.WAITING || r.status() == ReportStatus.IN_PROGRESS) {
                    openCount++;
                }
                highest = ReportPriority.max(highest, r.priority());
                if (reasons.size() < 4) {
                    reasons.add(r.reason());
                }
            }
            return Optional.of(new ReportedPlayerSummary(
                    reportedUuid,
                    latest.reportedName(),
                    latest.reportedCount24h(),
                    openCount,
                    reports.size(),
                    highest,
                    latest.serverName(),
                    latest.createdAt(),
                    latest,
                    new ArrayList<>(reasons)
            ));
        });
    }

    public CompletableFuture<Boolean> hasRecentDuplicate(UUID reporterUuid, UUID reportedUuid, long windowSeconds) {
        return CompletableFuture.supplyAsync(() -> {
            long cutoff = System.currentTimeMillis() - (windowSeconds * 1000L);
            String sql = "SELECT 1 FROM sr_reports WHERE reporter_uuid = ? AND reported_uuid = ? AND created_at >= ? LIMIT 1";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, reporterUuid.toString());
                ps.setString(2, reportedUuid.toString());
                ps.setLong(3, cutoff);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            } catch (SQLException e) {
                throw new RuntimeException("Failed to check duplicate report", e);
            }
        }, executor);
    }

    public CompletableFuture<Void> updateReportStatus(int id, ReportStatus status, UUID handlerUuid, String handlerName) {
        return CompletableFuture.runAsync(() -> {
            String sql = "UPDATE sr_reports SET status = ?, handler_uuid = ?, handler_name = ?, updated_at = ? WHERE id = ?";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, status.name());
                ps.setString(2, handlerUuid != null ? handlerUuid.toString() : null);
                ps.setString(3, handlerName);
                ps.setLong(4, System.currentTimeMillis());
                ps.setInt(5, id);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new RuntimeException("Failed to update report status", e);
            }
        }, executor);
    }

    public CompletableFuture<Void> closeReportWithReason(int id, String closeReason, UUID handlerUuid, String handlerName) {
        return CompletableFuture.runAsync(() -> {
            long now = System.currentTimeMillis();
            String sql = "UPDATE sr_reports SET status = 'DONE', close_reason = ?, closed_at = ?, handler_uuid = ?, handler_name = ?, updated_at = ? WHERE id = ?";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, closeReason);
                ps.setLong(2, now);
                ps.setString(3, handlerUuid != null ? handlerUuid.toString() : null);
                ps.setString(4, handlerName);
                ps.setLong(5, now);
                ps.setInt(6, id);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new RuntimeException("Failed to close report with reason", e);
            }
        }, executor);
    }

    public CompletableFuture<Void> updateReportPriority(int id, ReportPriority priority) {
        return CompletableFuture.runAsync(() -> {
            String sql = "UPDATE sr_reports SET priority = ?, updated_at = ? WHERE id = ?";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, priority.name());
                ps.setLong(2, System.currentTimeMillis());
                ps.setInt(3, id);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new RuntimeException("Failed to update report priority", e);
            }
        }, executor);
    }

    public CompletableFuture<Integer> resolveAllOpenForPlayer(UUID reportedUuid, String closeReason, UUID handlerUuid, String handlerName) {
        return CompletableFuture.supplyAsync(() -> {
            long now = System.currentTimeMillis();
            String sql = """
                    UPDATE sr_reports
                    SET status = 'DONE', close_reason = ?, closed_at = ?, handler_uuid = ?, handler_name = ?, updated_at = ?
                    WHERE reported_uuid = ? AND status IN ('OPEN', 'WAITING', 'IN_PROGRESS')
                    """;
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, closeReason);
                ps.setLong(2, now);
                ps.setString(3, handlerUuid != null ? handlerUuid.toString() : null);
                ps.setString(4, handlerName);
                ps.setLong(5, now);
                ps.setString(6, reportedUuid.toString());
                return ps.executeUpdate();
            } catch (SQLException e) {
                throw new RuntimeException("Failed to resolve player reports", e);
            }
        }, executor);
    }

    public CompletableFuture<Void> deleteReport(int id) {
        return CompletableFuture.runAsync(() -> {
            try (Connection conn = dataSource.getConnection()) {
                try (PreparedStatement ps1 = conn.prepareStatement("DELETE FROM sr_comments WHERE report_id = ?")) {
                    ps1.setInt(1, id);
                    ps1.executeUpdate();
                }
                try (PreparedStatement ps2 = conn.prepareStatement("DELETE FROM sr_reports WHERE id = ?")) {
                    ps2.setInt(1, id);
                    ps2.executeUpdate();
                }
            } catch (SQLException e) {
                throw new RuntimeException("Failed to delete report #" + id, e);
            }
        }, executor);
    }

    public CompletableFuture<Void> updateDiscordMessageId(int reportId, String messageId) {
        return CompletableFuture.runAsync(() -> {
            String sql = "UPDATE sr_reports SET discord_message_id = ? WHERE id = ?";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, messageId);
                ps.setInt(2, reportId);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new RuntimeException("Failed to update discord_message_id", e);
            }
        }, executor);
    }

    public CompletableFuture<ReportComment> addComment(int reportId, UUID authorUuid, String authorName, String content) {
        return CompletableFuture.supplyAsync(() -> {
            long now = System.currentTimeMillis();
            String sql = "INSERT INTO sr_comments (report_id, author_uuid, author_name, content, created_at) VALUES (?, ?, ?, ?, ?)";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setInt(1, reportId);
                ps.setString(2, authorUuid.toString());
                ps.setString(3, authorName);
                ps.setString(4, content);
                ps.setLong(5, now);
                ps.executeUpdate();
                int id = -1;
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) id = keys.getInt(1);
                }
                return new ReportComment(id, reportId, authorUuid, authorName, content, now);
            } catch (SQLException e) {
                throw new RuntimeException("Failed to add comment", e);
            }
        }, executor);
    }

    public CompletableFuture<List<ReportComment>> getComments(int reportId) {
        return CompletableFuture.supplyAsync(() -> {
            String sql = "SELECT * FROM sr_comments WHERE report_id = ? ORDER BY created_at ASC";
            List<ReportComment> list = new ArrayList<>();
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, reportId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        list.add(new ReportComment(
                                rs.getInt("id"),
                                rs.getInt("report_id"),
                                UUID.fromString(rs.getString("author_uuid")),
                                rs.getString("author_name"),
                                rs.getString("content"),
                                rs.getLong("created_at")
                        ));
                    }
                }
                return list;
            } catch (SQLException e) {
                throw new RuntimeException("Failed to load comments", e);
            }
        }, executor);
    }

    public CompletableFuture<StaffPreferences> getStaffPreferences(UUID uuid) {
        return CompletableFuture.supplyAsync(() -> {
            String sql = "SELECT notifications_enabled, language FROM sr_staff_prefs WHERE uuid = ?";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return new StaffPreferences(uuid, rs.getBoolean("notifications_enabled"), rs.getString("language"));
                    }
                }
                return new StaffPreferences(uuid, true, null);
            } catch (SQLException e) {
                throw new RuntimeException("Failed to load staff preferences", e);
            }
        }, executor);
    }

    public CompletableFuture<Void> saveStaffPreferences(StaffPreferences prefs) {
        return CompletableFuture.runAsync(() -> {
            String sql = mysql
                    ? "INSERT INTO sr_staff_prefs (uuid, notifications_enabled, language) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE notifications_enabled = VALUES(notifications_enabled), language = VALUES(language)"
                    : "INSERT INTO sr_staff_prefs (uuid, notifications_enabled, language) VALUES (?, ?, ?) ON CONFLICT(uuid) DO UPDATE SET notifications_enabled = excluded.notifications_enabled, language = excluded.language";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, prefs.getUuid().toString());
                ps.setBoolean(2, prefs.isNotificationsEnabled());
                ps.setString(3, prefs.getLanguage());
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new RuntimeException("Failed to save staff preferences", e);
            }
        }, executor);
    }

    public CompletableFuture<GlobalStats> getStats() {
        return CompletableFuture.supplyAsync(() -> {
            long cutoff = System.currentTimeMillis() - TWENTY_FOUR_HOURS_MS;
            String sql = """
                    SELECT
                        SUM(CASE WHEN status = 'OPEN' THEN 1 ELSE 0 END) AS open_cnt,
                        SUM(CASE WHEN status = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS prog_cnt,
                        SUM(CASE WHEN created_at >= ? THEN 1 ELSE 0 END) AS last24_cnt
                    FROM sr_reports
                    """;
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setLong(1, cutoff);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return new GlobalStats(
                                rs.getInt("open_cnt"),
                                rs.getInt("prog_cnt"),
                                rs.getInt("last24_cnt")
                        );
                    }
                }
                return new GlobalStats(0, 0, 0);
            } catch (SQLException e) {
                throw new RuntimeException("Failed to load global stats", e);
            }
        }, executor);
    }

    private int countReportsLast24hSync(Connection conn, UUID reportedUuid, long now) throws SQLException {
        String sql = "SELECT COUNT(*) FROM sr_reports WHERE reported_uuid = ? AND created_at >= ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, reportedUuid.toString());
            ps.setLong(2, now - TWENTY_FOUR_HOURS_MS);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private Report mapReport(ResultSet rs) throws SQLException {
        String handlerUuidStr = rs.getString("handler_uuid");
        UUID handlerUuid = (handlerUuidStr != null && !handlerUuidStr.isBlank()) ? UUID.fromString(handlerUuidStr) : null;
        long closedAtRaw = rs.getLong("closed_at");
        Long closedAt = rs.wasNull() ? null : closedAtRaw;
        return new Report(
                rs.getInt("id"),
                UUID.fromString(rs.getString("reporter_uuid")),
                rs.getString("reporter_name"),
                UUID.fromString(rs.getString("reported_uuid")),
                rs.getString("reported_name"),
                rs.getString("reason"),
                OffenseType.fromString(rs.getString("offense_type")),
                ReportPriority.fromString(rs.getString("priority")),
                rs.getString("server_name"),
                ReportStatus.fromString(rs.getString("status")),
                handlerUuid,
                rs.getString("handler_name"),
                rs.getString("close_reason"),
                closedAt,
                rs.getLong("created_at"),
                rs.getLong("updated_at"),
                rs.getString("discord_message_id"),
                rs.getInt("comments_count"),
                rs.getInt("count_24h")
        );
    }
}
