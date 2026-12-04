package dev.eychro.solarReports.gui;

import dev.eychro.solarReports.SolarReports;
import dev.eychro.solarReports.i18n.LanguageManager;
import dev.eychro.solarReports.model.*;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class GuiManager implements Listener {

    private static final int ITEMS_PER_PAGE = 36;

    private enum ChatPromptType {
        COMMENT,
        CUSTOM_CLOSE_REASON
    }

    private record PendingChatPrompt(ChatPromptType type, int reportId) {}

    private record ViewState(boolean booksView, QueueFilter queueFilter, OffenseType offenseFilter, SortMode sort, int page) {}

    private final SolarReports plugin;
    private final Map<UUID, PendingChatPrompt> pendingChatPrompts = new ConcurrentHashMap<>();
    private final Map<UUID, ViewState> lastViewState = new ConcurrentHashMap<>();
    private DateTimeFormatter dateFormatter;

    public GuiManager(SolarReports plugin) {
        this.plugin = plugin;
        reloadDateFormat();
    }

    public void reloadDateFormat() {
        String pattern = plugin.getConfig().getString("date-format", "dd.MM.yyyy HH:mm:ss");
        try {
            this.dateFormatter = DateTimeFormatter.ofPattern(pattern).withZone(ZoneId.systemDefault());
        } catch (IllegalArgumentException e) {
            this.dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss").withZone(ZoneId.systemDefault());
        }
    }

    public void closeAllOpenGuis() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof SolarGui) {
                player.closeInventory();
            }
        }
    }

    private String formatTime(long epochMs) {
        return dateFormatter.format(Instant.ofEpochMilli(epochMs));
    }

    private void handleDbError(Player staff, Throwable ex) {
        plugin.getLogger().warning("Database error in GUI: " + ex.getMessage());
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (staff.isOnline()) {
                plugin.getLanguageManager().send(staff, "chat.db-error");
                plugin.playSound(staff, "error");
            }
        });
    }

    // =========================================================================
    //  1. MAIN REPORT QUEUE GUI (Player Heads Mode <-> All Report Books Mode)
    // =========================================================================

    public void openMainGui(Player staff) {
        ViewState prev = lastViewState.get(staff.getUniqueId());
        if (prev != null) {
            openMainGui(staff, prev.booksView(), prev.queueFilter(), prev.offenseFilter(), prev.sort(), prev.page());
            return;
        }
        boolean defaultBooks = "BOOKS".equalsIgnoreCase(plugin.getConfig().getString("features.default-view", "HEADS"));
        SortMode defaultSort = plugin.isFeatureEnabled("priorities") ? SortMode.PRIORITY : SortMode.NEWEST;
        openMainGui(staff, defaultBooks, QueueFilter.QUEUE, null, defaultSort, 0);
    }

    public void openMainGui(Player staff, boolean booksView, QueueFilter queueFilter,
                            OffenseType offenseFilter, SortMode sort, int page) {
        if (!plugin.isFeatureEnabled("staff-gui")) {
            plugin.getLanguageManager().send(staff, "chat.feature-disabled");
            return;
        }
        lastViewState.put(staff.getUniqueId(), new ViewState(booksView, queueFilter, offenseFilter, sort, page));

        plugin.getStorage().getStats().thenAccept(stats -> {
            if (booksView) {
                plugin.getStorage().getReports(queueFilter, offenseFilter, sort)
                        .thenAccept(reports -> Bukkit.getScheduler().runTask(plugin, () ->
                                renderMainBooksGui(staff, reports, stats, queueFilter, offenseFilter, sort, page)))
                        .exceptionally(ex -> { handleDbError(staff, ex); return null; });
            } else {
                plugin.getStorage().getReportedPlayerSummaries(queueFilter, offenseFilter, sort)
                        .thenAccept(summaries -> Bukkit.getScheduler().runTask(plugin, () ->
                                renderMainHeadsGui(staff, summaries, stats, queueFilter, offenseFilter, sort, page)))
                        .exceptionally(ex -> { handleDbError(staff, ex); return null; });
            }
        }).exceptionally(ex -> { handleDbError(staff, ex); return null; });
    }

    private void renderMainHeadsGui(Player staff, List<ReportedPlayerSummary> summaries,
                                    GlobalStats stats, QueueFilter queueFilter,
                                    OffenseType offenseFilter, SortMode sort, int page) {
        if (!staff.isOnline()) return;
        LanguageManager lang = plugin.getLanguageManager();
        String staffLang = lang.resolveLanguage(staff);

        int maxPage = Math.max(1, (int) Math.ceil(summaries.size() / (double) ITEMS_PER_PAGE));
        int safePage = Math.max(0, Math.min(page, maxPage - 1));

        Component title = lang.guiText(staff, "gui.main-title-heads",
                Placeholder.unparsed("page", String.valueOf(safePage + 1)),
                Placeholder.unparsed("max", String.valueOf(maxPage)));

        SolarGui gui = new SolarGui(54, title);
        populateTopBar(gui, staff, staffLang, false, stats, queueFilter, offenseFilter, sort, safePage);

        int start = safePage * ITEMS_PER_PAGE;
        int end = Math.min(start + ITEMS_PER_PAGE, summaries.size());

        if (summaries.isEmpty()) {
            gui.setItem(22, SolarGui.item(Material.PAPER,
                    lang.guiText(staff, "gui.controls.empty-name"),
                    lang.guiLore(staff, "gui.controls.empty-lore"), false));
        } else {
            for (int i = start; i < end; i++) {
                int slot = 9 + (i - start);
                ReportedPlayerSummary summary = summaries.get(i);
                ItemStack head = buildPlayerSummaryHead(staff, staffLang, summary, updatedHead -> {
                    if (staff.isOnline() && staff.getOpenInventory().getTopInventory().getHolder() == gui) {
                        gui.updateItemOnly(slot, updatedHead);
                    }
                });
                gui.setItem(slot, head, e -> {
                    plugin.playSound(staff, "gui-click");
                    if (e.getClick() == ClickType.RIGHT || e.getClick() == ClickType.SHIFT_RIGHT) {
                        openPlayerBooks(staff, summary.reportedUuid(), summary.reportedName(), 0);
                    } else {
                        openUserManagement(staff, summary.reportedUuid());
                    }
                });
            }
        }

        populateBottomBar(gui, staff, false, queueFilter, offenseFilter, sort, safePage, maxPage);
        staff.openInventory(gui.getInventory());
    }

    private void renderMainBooksGui(Player staff, List<Report> reports,
                                    GlobalStats stats, QueueFilter queueFilter,
                                    OffenseType offenseFilter, SortMode sort, int page) {
        if (!staff.isOnline()) return;
        LanguageManager lang = plugin.getLanguageManager();
        String staffLang = lang.resolveLanguage(staff);

        int maxPage = Math.max(1, (int) Math.ceil(reports.size() / (double) ITEMS_PER_PAGE));
        int safePage = Math.max(0, Math.min(page, maxPage - 1));

        Component title = lang.guiText(staff, "gui.main-title-books",
                Placeholder.unparsed("page", String.valueOf(safePage + 1)),
                Placeholder.unparsed("max", String.valueOf(maxPage)));

        SolarGui gui = new SolarGui(54, title);
        populateTopBar(gui, staff, staffLang, true, stats, queueFilter, offenseFilter, sort, safePage);

        int start = safePage * ITEMS_PER_PAGE;
        int end = Math.min(start + ITEMS_PER_PAGE, reports.size());

        if (reports.isEmpty()) {
            gui.setItem(22, SolarGui.item(Material.PAPER,
                    lang.guiText(staff, "gui.controls.empty-name"),
                    lang.guiLore(staff, "gui.controls.empty-lore"), false));
        } else {
            for (int i = start; i < end; i++) {
                int slot = 9 + (i - start);
                Report report = reports.get(i);
                ItemStack book = buildReportBook(staff, staffLang, report);
                gui.setItem(slot, book, e -> handleReportBookClick(staff, report, e.getClick(),
                        () -> openMainGui(staff, true, queueFilter, offenseFilter, sort, safePage)));
            }
        }

        populateBottomBar(gui, staff, true, queueFilter, offenseFilter, sort, safePage, maxPage);
        staff.openInventory(gui.getInventory());
    }

    private void populateTopBar(SolarGui gui, Player staff, String staffLang, boolean booksView,
                                GlobalStats stats, QueueFilter queueFilter,
                                OffenseType offenseFilter, SortMode sort, int page) {
        LanguageManager lang = plugin.getLanguageManager();
        ItemStack border = SolarGui.glass(Material.GRAY_STAINED_GLASS_PANE);

        // Slot 0: Sort Mode (Clock)
        if (plugin.isFeatureEnabled("sorting")) {
            gui.setItem(0, SolarGui.item(Material.CLOCK,
                    lang.guiText(staff, "gui.controls.sort-name", Placeholder.unparsed("mode", lang.sortLabel(staffLang, sort))),
                    lang.guiLore(staff, "gui.controls.sort-lore"), false), e -> {
                plugin.playSound(staff, "gui-click");
                SortMode next = sort.next();
                if (next == SortMode.PRIORITY && !plugin.isFeatureEnabled("priorities")) {
                    next = next.next();
                }
                openMainGui(staff, booksView, queueFilter, offenseFilter, next, 0);
            });
        }

        // Slot 1: Offense / Type Filter (Hopper)
        if (plugin.isFeatureEnabled("offense-filter")) {
            gui.setItem(1, SolarGui.item(Material.HOPPER,
                    lang.guiText(staff, "gui.controls.offense-name",
                            Placeholder.unparsed("offense", lang.offenseLabel(staffLang, offenseFilter))),
                    lang.guiLore(staff, "gui.controls.offense-lore"), offenseFilter != null), e -> {
                plugin.playSound(staff, "gui-click");
                openMainGui(staff, booksView, queueFilter, OffenseType.nextFilter(offenseFilter), sort, 0);
            });
        }

        // Slot 2: Status / Queue Filter (Spyglass)
        if (plugin.isFeatureEnabled("status-filter")) {
            String filterText = switch (queueFilter) {
                case QUEUE -> lang.toMiniMessage(lang.raw(staffLang, "gui.controls.filter-queue"));
                case ALL -> lang.toMiniMessage(lang.raw(staffLang, "gui.controls.filter-all"));
                default -> lang.statusRaw(staffLang, ReportStatus.fromString(queueFilter.name()));
            };
            gui.setItem(2, SolarGui.item(Material.SPYGLASS,
                    lang.guiText(staff, "gui.controls.filter-name", Placeholder.parsed("filter", filterText)),
                    lang.guiLore(staff, "gui.controls.filter-lore"), queueFilter != QueueFilter.ALL), e -> {
                plugin.playSound(staff, "gui-click");
                openMainGui(staff, booksView, queueFilter.next(), offenseFilter, sort, 0);
            });
        }

        // Slot 4: Global Stats & Refresh Page (Nether Star)
        if (plugin.isFeatureEnabled("stats-refresh-button")) {
            gui.setItem(4, SolarGui.item(Material.NETHER_STAR,
                    lang.guiText(staff, "gui.controls.stats-name"),
                    lang.guiLore(staff, "gui.controls.stats-lore",
                            Placeholder.unparsed("open", String.valueOf(stats.openCount())),
                            Placeholder.unparsed("in_progress", String.valueOf(stats.inProgressCount())),
                            Placeholder.unparsed("last_24h", String.valueOf(stats.last24hCount()))),
                    false), e -> {
                plugin.playSound(staff, "gui-click");
                openMainGui(staff, booksView, queueFilter, offenseFilter, sort, page);
            });
        }

        // Slot 7: One-Click Language Setting (Globe Banner Pattern)
        if (plugin.isFeatureEnabled("language-selector")) {
            gui.setItem(7, SolarGui.item(Material.GLOBE_BANNER_PATTERN,
                    lang.guiText(staff, "gui.controls.lang-name",
                            Placeholder.unparsed("lang", staffLang.toUpperCase(Locale.ROOT))),
                    lang.guiLore(staff, "gui.controls.lang-lore"), false), e -> {
                String nextLang = lang.nextLanguage(staffLang);
                plugin.setPlayerLanguage(staff, nextLang);
                plugin.playSound(staff, "gui-click");
                openMainGui(staff, booksView, queueFilter, offenseFilter, sort, page);
            });
        }

        // Slot 8: Staff Notifications Toggle (Lime Dye / Gray Dye)
        if (plugin.isFeatureEnabled("notification-toggle")) {
            boolean notifyOn = plugin.isNotificationsEnabled(staff.getUniqueId());
            gui.setItem(8, SolarGui.item(notifyOn ? Material.LIME_DYE : Material.GRAY_DYE,
                    lang.guiText(staff, notifyOn ? "gui.controls.notify-on-name" : "gui.controls.notify-off-name"),
                    lang.guiLore(staff, "gui.controls.notify-lore"), notifyOn), e -> {
                if (!staff.hasPermission("solarreports.toggle")) {
                    lang.send(staff, "chat.no-permission");
                    plugin.playSound(staff, "error");
                    return;
                }
                plugin.toggleNotifications(staff);
                openMainGui(staff, booksView, queueFilter, offenseFilter, sort, page);
            });
        }

        gui.fillRow(0, border);
    }

    private void populateBottomBar(SolarGui gui, Player staff, boolean booksView,
                                   QueueFilter queueFilter, OffenseType offenseFilter,
                                   SortMode sort, int page, int maxPage) {
        LanguageManager lang = plugin.getLanguageManager();
        ItemStack border = SolarGui.glass(Material.GRAY_STAINED_GLASS_PANE);

        if (page > 0) {
            gui.setItem(45, SolarGui.item(Material.ARROW, lang.guiText(staff, "gui.controls.prev-page"), null, false), e -> {
                plugin.playSound(staff, "gui-click");
                openMainGui(staff, booksView, queueFilter, offenseFilter, sort, page - 1);
            });
        }

        // Slot 49: Single View Mode Switch Button (Heads <-> Books)
        if (plugin.isFeatureEnabled("view-mode-toggle")) {
            gui.setItem(49, SolarGui.item(booksView ? Material.PLAYER_HEAD : Material.BOOK,
                    lang.guiText(staff, booksView ? "gui.controls.view-books-name" : "gui.controls.view-heads-name"),
                    lang.guiLore(staff, "gui.controls.view-lore"), false), e -> {
                plugin.playSound(staff, "gui-click");
                openMainGui(staff, !booksView, queueFilter, offenseFilter, sort, 0);
            });
        }

        if (page + 1 < maxPage) {
            gui.setItem(53, SolarGui.item(Material.ARROW, lang.guiText(staff, "gui.controls.next-page"), null, false), e -> {
                plugin.playSound(staff, "gui-click");
                openMainGui(staff, booksView, queueFilter, offenseFilter, sort, page + 1);
            });
        }

        gui.fillRow(5, border);
    }

    // =========================================================================
    //  2. USER MANAGEMENT GUI
    // =========================================================================

    public void openUserManagement(Player staff, UUID reportedUuid) {
        plugin.getStorage().getPlayerSummary(reportedUuid)
                .thenAccept(optSummary -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!staff.isOnline()) return;
                    if (optSummary.isEmpty()) {
                        openMainGui(staff);
                        return;
                    }
                    renderUserManagementGui(staff, optSummary.get());
                }))
                .exceptionally(ex -> { handleDbError(staff, ex); return null; });
    }

    private void renderUserManagementGui(Player staff, ReportedPlayerSummary summary) {
        LanguageManager lang = plugin.getLanguageManager();
        String staffLang = lang.resolveLanguage(staff);

        Component title = lang.guiText(staff, "gui.user-title",
                Placeholder.unparsed("player", summary.reportedName()));
        SolarGui gui = new SolarGui(45, title);
        ItemStack border = SolarGui.glass(Material.GRAY_STAINED_GLASS_PANE);

        // Slot 13: Reported Player Head
        ItemStack head = buildPlayerSummaryHead(staff, staffLang, summary, updated -> {
            if (staff.isOnline() && staff.getOpenInventory().getTopInventory().getHolder() == gui) {
                gui.updateItemOnly(13, updated);
            }
        });
        gui.setItem(13, head);

        // Slot 20: Teleport / Cross-Server Connect
        if (plugin.isFeatureEnabled("teleport")) {
            gui.setItem(20, SolarGui.item(Material.ENDER_PEARL,
                    lang.guiText(staff, "gui.user-mgmt.teleport-name"),
                    lang.guiLore(staff, "gui.user-mgmt.teleport-lore",
                            Placeholder.unparsed("server", summary.lastServer())),
                    false), e -> handleTeleportAction(staff, summary.reportedName(), summary.lastServer()));
        }

        // Slot 22: Report History (Opens ALL reports — open + closed — as Books!)
        gui.setItem(22, SolarGui.item(Material.BOOK,
                lang.guiText(staff, "gui.user-mgmt.history-name"),
                lang.guiLore(staff, "gui.user-mgmt.history-lore",
                        Placeholder.unparsed("player", summary.reportedName()),
                        Placeholder.unparsed("total", String.valueOf(summary.totalReports())),
                        Placeholder.unparsed("count_24h", String.valueOf(summary.reportsLast24h()))),
                true), e -> {
            plugin.playSound(staff, "gui-click");
            openPlayerBooks(staff, summary.reportedUuid(), summary.reportedName(), 0);
        });

        // Slot 24: Resolve All Open Reports
        if (plugin.isFeatureEnabled("bulk-resolve")) {
            gui.setItem(24, SolarGui.item(Material.LIME_CONCRETE,
                    lang.guiText(staff, "gui.user-mgmt.resolve-all-name"),
                    lang.guiLore(staff, "gui.user-mgmt.resolve-all-lore",
                            Placeholder.unparsed("player", summary.reportedName())),
                    false), e -> {
                if (!staff.hasPermission("solarreports.manage")) {
                    lang.send(staff, "chat.no-permission");
                    plugin.playSound(staff, "error");
                    return;
                }
                String verifiedLabel = lang.raw(staffLang, "close-reason.VERIFIED");
                plugin.getStorage().resolveAllOpenForPlayer(summary.reportedUuid(), verifiedLabel, staff.getUniqueId(), staff.getName())
                        .thenRun(() -> Bukkit.getScheduler().runTask(plugin, () -> {
                            lang.send(staff, "chat.bulk-resolved", Placeholder.unparsed("target", summary.reportedName()));
                            plugin.playSound(staff, "status-change");
                            openUserManagement(staff, summary.reportedUuid());
                        }))
                        .exceptionally(ex -> { handleDbError(staff, ex); return null; });
            });
        }

        // Slot 31: Quick Inspect Latest Report
        Report latest = summary.latestReport();
        gui.setItem(31, SolarGui.item(Material.WRITABLE_BOOK,
                lang.guiText(staff, "gui.user-mgmt.latest-name",
                        Placeholder.unparsed("id", String.valueOf(latest.id()))),
                lang.guiLore(staff, "gui.user-mgmt.latest-lore",
                        Placeholder.unparsed("reason", latest.reason()),
                        Placeholder.unparsed("reporter", latest.reporterName()),
                        Placeholder.parsed("status", lang.statusRaw(staffLang, latest.status()))),
                false), e -> {
            plugin.playSound(staff, "gui-click");
            openReportDetail(staff, latest.id());
        });

        // Slot 36: Back
        gui.setItem(36, SolarGui.item(Material.ARROW, lang.guiText(staff, "gui.controls.back"), null, false), e -> {
            plugin.playSound(staff, "gui-click");
            openMainGui(staff);
        });

        gui.fillBorder(border);
        staff.openInventory(gui.getInventory());
    }

    // =========================================================================
    //  3. PLAYER REPORT HISTORY AS BOOKS GUI (Open + Closed Reports)
    // =========================================================================

    public void openPlayerBooks(Player staff, UUID reportedUuid, String reportedName, int page) {
        plugin.getStorage().getReportsForPlayer(reportedUuid)
                .thenAccept(reports -> Bukkit.getScheduler().runTask(plugin, () ->
                        renderPlayerBooksGui(staff, reportedUuid, reportedName, reports, page)))
                .exceptionally(ex -> { handleDbError(staff, ex); return null; });
    }

    private void renderPlayerBooksGui(Player staff, UUID reportedUuid, String reportedName,
                                      List<Report> reports, int page) {
        if (!staff.isOnline()) return;
        LanguageManager lang = plugin.getLanguageManager();
        String staffLang = lang.resolveLanguage(staff);

        int maxPage = Math.max(1, (int) Math.ceil(reports.size() / (double) ITEMS_PER_PAGE));
        int safePage = Math.max(0, Math.min(page, maxPage - 1));

        Component title = lang.guiText(staff, "gui.player-books-title",
                Placeholder.unparsed("player", reportedName),
                Placeholder.unparsed("page", String.valueOf(safePage + 1)),
                Placeholder.unparsed("max", String.valueOf(maxPage)));

        SolarGui gui = new SolarGui(54, title);
        ItemStack border = SolarGui.glass(Material.GRAY_STAINED_GLASS_PANE);

        // Slot 4: Properly labeled Player Head
        Component headName = lang.guiText(staff, "gui.player-books.head-name",
                Placeholder.unparsed("player", reportedName));
        List<Component> headLore = lang.guiLore(staff, "gui.player-books.head-lore",
                Placeholder.unparsed("total", String.valueOf(reports.size())));
        ItemStack topHead = plugin.getSkinService().createPlayerHead(reportedUuid, reportedName, updated -> {
            ItemMeta m = updated.getItemMeta();
            m.displayName(headName);
            m.lore(headLore);
            updated.setItemMeta(m);
            if (staff.isOnline() && staff.getOpenInventory().getTopInventory().getHolder() == gui) {
                gui.updateItemOnly(4, updated);
            }
        });
        ItemMeta topMeta = topHead.getItemMeta();
        topMeta.displayName(headName);
        topMeta.lore(headLore);
        topHead.setItemMeta(topMeta);
        gui.setItem(4, topHead);
        gui.fillRow(0, border);

        int start = safePage * ITEMS_PER_PAGE;
        int end = Math.min(start + ITEMS_PER_PAGE, reports.size());

        if (reports.isEmpty()) {
            gui.setItem(22, SolarGui.item(Material.PAPER,
                    lang.guiText(staff, "gui.controls.empty-name"),
                    lang.guiLore(staff, "gui.controls.empty-lore"), false));
        } else {
            for (int i = start; i < end; i++) {
                int slot = 9 + (i - start);
                Report report = reports.get(i);
                ItemStack book = buildReportBook(staff, staffLang, report);
                gui.setItem(slot, book, e -> handleReportBookClick(staff, report, e.getClick(),
                        () -> openPlayerBooks(staff, reportedUuid, reportedName, safePage)));
            }
        }

        gui.setItem(45, SolarGui.item(Material.ARROW, lang.guiText(staff, "gui.controls.back"), null, false), e -> {
            plugin.playSound(staff, "gui-click");
            openUserManagement(staff, reportedUuid);
        });
        if (safePage > 0) {
            gui.setItem(48, SolarGui.item(Material.PAPER, lang.guiText(staff, "gui.controls.prev-page"), null, false), e -> {
                plugin.playSound(staff, "gui-click");
                openPlayerBooks(staff, reportedUuid, reportedName, safePage - 1);
            });
        }
        if (safePage + 1 < maxPage) {
            gui.setItem(50, SolarGui.item(Material.PAPER, lang.guiText(staff, "gui.controls.next-page"), null, false), e -> {
                plugin.playSound(staff, "gui-click");
                openPlayerBooks(staff, reportedUuid, reportedName, safePage + 1);
            });
        }
        gui.fillRow(5, border);

        staff.openInventory(gui.getInventory());
    }

    // =========================================================================
    //  4. REPORT DETAIL GUI
    // =========================================================================

    public void openReportDetail(Player staff, int reportId) {
        plugin.getStorage().getReport(reportId).thenAccept(optReport -> {
            if (optReport.isEmpty()) {
                Bukkit.getScheduler().runTask(plugin, () ->
                        plugin.getLanguageManager().send(staff, "chat.report-not-found",
                                Placeholder.unparsed("id", String.valueOf(reportId))));
                return;
            }
            Report report = optReport.get();
            plugin.getStorage().getComments(reportId)
                    .thenAccept(comments -> Bukkit.getScheduler().runTask(plugin, () ->
                            renderReportDetailGui(staff, report, comments)))
                    .exceptionally(ex -> { handleDbError(staff, ex); return null; });
        }).exceptionally(ex -> { handleDbError(staff, ex); return null; });
    }

    private void renderReportDetailGui(Player staff, Report report, List<ReportComment> comments) {
        if (!staff.isOnline()) return;
        LanguageManager lang = plugin.getLanguageManager();
        String staffLang = lang.resolveLanguage(staff);

        Component title = lang.guiText(staff, "gui.detail-title",
                Placeholder.unparsed("id", String.valueOf(report.id())),
                Placeholder.unparsed("player", report.reportedName()));
        SolarGui gui = new SolarGui(45, title);
        ItemStack border = SolarGui.glass(Material.GRAY_STAINED_GLASS_PANE);

        // Slot 13: Report Info Head
        ItemStack infoHead = buildReportHead(staff, staffLang, report, updated -> {
            if (staff.isOnline() && staff.getOpenInventory().getTopInventory().getHolder() == gui) {
                gui.updateItemOnly(13, updated);
            }
        });
        gui.setItem(13, infoHead);

        // Row 3: Status & Action controls
        gui.setItem(19, SolarGui.item(Material.NAME_TAG,
                lang.guiText(staff, "gui.detail.claim-name"),
                lang.guiLore(staff, "gui.detail.claim-lore"), false), e ->
                changeStatus(staff, report, ReportStatus.IN_PROGRESS, () -> openReportDetail(staff, report.id())));

        gui.setItem(20, SolarGui.item(Material.ORANGE_DYE,
                lang.guiText(staff, "gui.detail.waiting-name"), null, report.status() == ReportStatus.WAITING), e ->
                changeStatus(staff, report, ReportStatus.WAITING, () -> openReportDetail(staff, report.id())));

        gui.setItem(21, SolarGui.item(Material.YELLOW_DYE,
                lang.guiText(staff, "gui.detail.progress-name"), null, report.status() == ReportStatus.IN_PROGRESS), e ->
                changeStatus(staff, report, ReportStatus.IN_PROGRESS, () -> openReportDetail(staff, report.id())));

        // Slot 22: Close Report (opens Close With Reason menu if enabled, otherwise closes directly)
        boolean closeReasonsEnabled = plugin.isFeatureEnabled("close-reasons");
        gui.setItem(22, SolarGui.item(Material.LIME_DYE,
                lang.guiText(staff, "gui.detail.done-name"),
                lang.guiLore(staff, closeReasonsEnabled ? "gui.detail.done-lore" : "gui.detail.done-simple-lore"),
                report.status() == ReportStatus.DONE), e -> {
            if (!staff.hasPermission("solarreports.manage")) {
                lang.send(staff, "chat.no-permission");
                plugin.playSound(staff, "error");
                return;
            }
            plugin.playSound(staff, "gui-click");
            if (closeReasonsEnabled) {
                openCloseReasonMenu(staff, report);
            } else {
                closeWithReason(staff, report, lang.raw(staffLang, "close-reason.VERIFIED"));
            }
        });

        gui.setItem(23, SolarGui.item(Material.CHEST,
                lang.guiText(staff, "gui.detail.archive-name"), null, report.status() == ReportStatus.ARCHIVED), e ->
                changeStatus(staff, report, ReportStatus.ARCHIVED, () -> openReportDetail(staff, report.id())));

        // Slot 24: Teleport to Reported
        if (plugin.isFeatureEnabled("teleport")) {
            gui.setItem(24, SolarGui.item(Material.ENDER_PEARL,
                    lang.guiText(staff, "gui.user-mgmt.teleport-name"),
                    lang.guiLore(staff, "gui.user-mgmt.teleport-lore",
                            Placeholder.unparsed("server", report.serverName())),
                    false), e -> handleTeleportAction(staff, report.reportedName(), report.serverName()));
        }

        // Slot 25: Delete Report
        gui.setItem(25, SolarGui.item(Material.BARRIER,
                lang.guiText(staff, "gui.detail.delete-name"),
                lang.guiLore(staff, "gui.detail.delete-lore"), false), e ->
                deleteReportAction(staff, report, () -> openPlayerBooks(staff, report.reportedUuid(), report.reportedName(), 0)));

        // Row 4: Priority selector + Comments
        if (plugin.isFeatureEnabled("priorities")) {
            gui.setItem(29, SolarGui.item(Material.BLAZE_POWDER,
                    lang.guiText(staff, "gui.detail.priority-name",
                            Placeholder.parsed("priority", lang.priorityRaw(staffLang, report.priority()))),
                    lang.guiLore(staff, "gui.detail.priority-lore"),
                    report.priority() == ReportPriority.HIGH || report.priority() == ReportPriority.URGENT), e -> {
                if (!staff.hasPermission("solarreports.manage")) {
                    lang.send(staff, "chat.no-permission");
                    plugin.playSound(staff, "error");
                    return;
                }
                ReportPriority next = report.priority().next();
                plugin.getStorage().updateReportPriority(report.id(), next)
                        .thenCompose(v -> plugin.getStorage().getReport(report.id()))
                        .thenAccept(optUpdated -> Bukkit.getScheduler().runTask(plugin, () -> {
                            lang.send(staff, "chat.priority-updated",
                                    Placeholder.unparsed("id", String.valueOf(report.id())),
                                    Placeholder.parsed("priority", lang.priorityRaw(staffLang, next)));
                            plugin.playSound(staff, "status-change");
                            optUpdated.ifPresent(r -> plugin.getDiscordService().updateReportEmbed(r));
                            openReportDetail(staff, report.id());
                        }))
                        .exceptionally(ex -> { handleDbError(staff, ex); return null; });
            });
        }

        if (plugin.isFeatureEnabled("comments")) {
            gui.setItem(31, SolarGui.item(Material.FEATHER,
                    lang.guiText(staff, "gui.detail.comment-add-name"),
                    lang.guiLore(staff, "gui.detail.comment-add-lore"), false), e -> {
                if (!staff.hasPermission("solarreports.manage")) {
                    lang.send(staff, "chat.no-permission");
                    plugin.playSound(staff, "error");
                    return;
                }
                staff.closeInventory();
                pendingChatPrompts.put(staff.getUniqueId(), new PendingChatPrompt(ChatPromptType.COMMENT, report.id()));
                lang.send(staff, "chat.comment-prompt", Placeholder.unparsed("id", String.valueOf(report.id())));
            });

            List<Component> commentLore = new ArrayList<>();
            if (comments.isEmpty()) {
                commentLore.add(lang.guiText(staff, "gui.detail.comments-empty"));
            } else {
                String lineTemplate = lang.raw(staffLang, "gui.detail.comment-line");
                for (ReportComment c : comments) {
                    commentLore.add(lang.guiParsed(lineTemplate,
                            Placeholder.unparsed("time", formatTime(c.createdAt())),
                            Placeholder.unparsed("author", c.authorName()),
                            Placeholder.unparsed("content", c.content())));
                }
            }
            gui.setItem(33, SolarGui.item(Material.WRITTEN_BOOK,
                    lang.guiText(staff, "gui.detail.comments-view-name",
                            Placeholder.unparsed("count", String.valueOf(comments.size()))),
                    commentLore, !comments.isEmpty()));
        }

        // Back button
        gui.setItem(36, SolarGui.item(Material.ARROW, lang.guiText(staff, "gui.controls.back"), null, false), e -> {
            plugin.playSound(staff, "gui-click");
            openPlayerBooks(staff, report.reportedUuid(), report.reportedName(), 0);
        });

        gui.fillBorder(border);
        staff.openInventory(gui.getInventory());
    }

    // =========================================================================
    //  5. CLOSE WITH REASON MENU
    // =========================================================================

    public void openCloseReasonMenu(Player staff, Report report) {
        LanguageManager lang = plugin.getLanguageManager();
        String staffLang = lang.resolveLanguage(staff);

        Component title = lang.guiText(staff, "gui.close-title",
                Placeholder.unparsed("id", String.valueOf(report.id())));
        SolarGui gui = new SolarGui(27, title);
        ItemStack border = SolarGui.glass(Material.GRAY_STAINED_GLASS_PANE);

        // Slot 10: Verified / Struck Out
        gui.setItem(10, SolarGui.item(Material.LIME_CONCRETE,
                lang.guiText(staff, "gui.close-menu.verified-name"),
                lang.guiLore(staff, "gui.close-menu.verified-lore"), false), e ->
                closeWithReason(staff, report, lang.raw(staffLang, "close-reason.VERIFIED")));

        // Slot 12: False Report
        gui.setItem(12, SolarGui.item(Material.RED_CONCRETE,
                lang.guiText(staff, "gui.close-menu.false-name"),
                lang.guiLore(staff, "gui.close-menu.false-lore"), false), e ->
                closeWithReason(staff, report, lang.raw(staffLang, "close-reason.FALSE_REPORT")));

        // Slot 14: Insufficient Evidence
        gui.setItem(14, SolarGui.item(Material.ORANGE_CONCRETE,
                lang.guiText(staff, "gui.close-menu.insufficient-name"),
                lang.guiLore(staff, "gui.close-menu.insufficient-lore"), false), e ->
                closeWithReason(staff, report, lang.raw(staffLang, "close-reason.INSUFFICIENT_EVIDENCE")));

        // Slot 16: Custom Reason (chat prompt)
        gui.setItem(16, SolarGui.item(Material.WRITABLE_BOOK,
                lang.guiText(staff, "gui.close-menu.custom-name"),
                lang.guiLore(staff, "gui.close-menu.custom-lore"), false), e -> {
            staff.closeInventory();
            pendingChatPrompts.put(staff.getUniqueId(), new PendingChatPrompt(ChatPromptType.CUSTOM_CLOSE_REASON, report.id()));
            lang.send(staff, "chat.close-reason-prompt", Placeholder.unparsed("id", String.valueOf(report.id())));
        });

        // Slot 18: Back
        gui.setItem(18, SolarGui.item(Material.ARROW, lang.guiText(staff, "gui.controls.back"), null, false), e -> {
            plugin.playSound(staff, "gui-click");
            openReportDetail(staff, report.id());
        });

        gui.fillBorder(border);
        staff.openInventory(gui.getInventory());
    }

    private void closeWithReason(Player staff, Report report, String closeReason) {
        LanguageManager lang = plugin.getLanguageManager();
        plugin.getStorage().closeReportWithReason(report.id(), closeReason, staff.getUniqueId(), staff.getName())
                .thenCompose(v -> plugin.getStorage().getReport(report.id()))
                .thenAccept(optUpdated -> Bukkit.getScheduler().runTask(plugin, () -> {
                    lang.send(staff, "chat.report-closed",
                            Placeholder.unparsed("id", String.valueOf(report.id())),
                            Placeholder.unparsed("close_reason", closeReason));
                    plugin.playSound(staff, "status-change");
                    plugin.getBungeeBridge().broadcastStatusUpdate(staff, report.id(), ReportStatus.DONE, staff.getName());
                    optUpdated.ifPresent(r -> plugin.getDiscordService().updateReportEmbed(r));
                    openPlayerBooks(staff, report.reportedUuid(), report.reportedName(), 0);
                }))
                .exceptionally(ex -> { handleDbError(staff, ex); return null; });
    }

    // =========================================================================
    //  ITEM BUILDERS
    // =========================================================================

    private ItemStack buildPlayerSummaryHead(Player staff, String staffLang, ReportedPlayerSummary summary,
                                             java.util.function.Consumer<ItemStack> onUpdated) {
        LanguageManager lang = plugin.getLanguageManager();
        String priorityBadge = "";
        if (plugin.isFeatureEnabled("priorities")) {
            ReportPriority priority = ReportPriority.max(summary.highestPriority(),
                    plugin.computeEscalatedPriority(summary.reportsLast24h()));
            priorityBadge = lang.priorityBadgeRaw(staffLang, priority);
        }

        TagResolver resolver = TagResolver.builder()
                .resolver(Placeholder.unparsed("player", summary.reportedName()))
                .resolver(Placeholder.parsed("priority_badge", priorityBadge))
                .resolver(Placeholder.unparsed("count_24h", String.valueOf(summary.reportsLast24h())))
                .resolver(Placeholder.unparsed("open_count", String.valueOf(summary.openReports())))
                .resolver(Placeholder.unparsed("total_count", String.valueOf(summary.totalReports())))
                .resolver(Placeholder.unparsed("server", summary.lastServer()))
                .resolver(Placeholder.unparsed("created", formatTime(summary.lastReportAt())))
                .build();

        Component displayName = lang.guiText(staff, "gui.player-head.name", resolver);
        List<String> rawLore = lang.rawList(staffLang, "gui.player-head.lore");
        String reasonLineTemplate = lang.raw(staffLang, "gui.player-head.reason-line");
        List<Component> lore = new ArrayList<>();
        for (String line : rawLore) {
            if (line.contains("<reasons>")) {
                for (String reason : summary.recentReasons()) {
                    lore.add(lang.guiParsed(reasonLineTemplate, Placeholder.unparsed("reason", reason)));
                }
            } else {
                lore.add(lang.guiParsed(line, resolver));
            }
        }

        ItemStack head = plugin.getSkinService().createPlayerHead(summary.reportedUuid(), summary.reportedName(), updated -> {
            ItemMeta meta = updated.getItemMeta();
            meta.displayName(displayName);
            meta.lore(lore);
            updated.setItemMeta(meta);
            onUpdated.accept(updated);
        });

        ItemMeta meta = head.getItemMeta();
        meta.displayName(displayName);
        meta.lore(lore);
        head.setItemMeta(meta);
        return head;
    }

    private ItemStack buildReportBook(Player staff, String staffLang, Report report) {
        LanguageManager lang = plugin.getLanguageManager();
        TagResolver resolver = reportResolver(lang, staffLang, report);

        Component name = lang.guiText(staff, "gui.report-book.name", resolver);
        List<Component> lore = buildReportLore(lang, staffLang, report, resolver);
        boolean glint = (plugin.isFeatureEnabled("priorities")
                && (report.priority() == ReportPriority.URGENT || report.priority() == ReportPriority.HIGH))
                || report.status() == ReportStatus.IN_PROGRESS;
        return SolarGui.item(Material.BOOK, name, lore, glint);
    }

    private ItemStack buildReportHead(Player staff, String staffLang, Report report,
                                      java.util.function.Consumer<ItemStack> onUpdated) {
        LanguageManager lang = plugin.getLanguageManager();
        TagResolver resolver = reportResolver(lang, staffLang, report);

        Component name = lang.guiText(staff, "gui.report-book.name", resolver);
        List<Component> lore = buildReportLore(lang, staffLang, report, resolver);

        ItemStack head = plugin.getSkinService().createPlayerHead(report.reportedUuid(), report.reportedName(), updated -> {
            ItemMeta meta = updated.getItemMeta();
            meta.displayName(name);
            meta.lore(lore);
            updated.setItemMeta(meta);
            onUpdated.accept(updated);
        });
        ItemMeta meta = head.getItemMeta();
        meta.displayName(name);
        meta.lore(lore);
        head.setItemMeta(meta);
        return head;
    }

    private List<Component> buildReportLore(LanguageManager lang, String staffLang, Report report, TagResolver resolver) {
        List<String> rawLines = lang.rawList(staffLang, "gui.report-book.lore");
        List<Component> lore = new ArrayList<>(rawLines.size());
        for (String line : rawLines) {
            if (line.contains("<priority_line>")) {
                if (plugin.isFeatureEnabled("priorities")) {
                    String label = lang.raw(staffLang, "gui.report-book.priority-label");
                    lore.add(lang.guiParsed(label, resolver));
                }
            } else if (line.contains("<comments_line>")) {
                if (plugin.isFeatureEnabled("comments")) {
                    String label = lang.raw(staffLang, "gui.report-book.comments-label");
                    lore.add(lang.guiParsed(label, resolver));
                }
            } else if (line.contains("<close_reason_line>")) {
                if (report.closeReason() != null && !report.closeReason().isBlank()) {
                    String label = lang.raw(staffLang, "gui.detail.close-reason-label");
                    lore.add(lang.guiParsed(label, Placeholder.unparsed("reason", report.closeReason())));
                }
            } else {
                lore.add(lang.guiParsed(line, resolver));
            }
        }
        return lore;
    }

    private TagResolver reportResolver(LanguageManager lang, String staffLang, Report report) {
        return TagResolver.builder()
                .resolver(Placeholder.unparsed("id", String.valueOf(report.id())))
                .resolver(Placeholder.unparsed("created", formatTime(report.createdAt())))
                .resolver(Placeholder.parsed("status", lang.statusRaw(staffLang, report.status())))
                .resolver(Placeholder.parsed("priority", lang.priorityRaw(staffLang, report.priority())))
                .resolver(Placeholder.unparsed("offense", lang.offenseLabel(staffLang, report.offenseType())))
                .resolver(Placeholder.unparsed("handler", report.displayHandler()))
                .resolver(Placeholder.unparsed("server", report.serverName()))
                .resolver(Placeholder.unparsed("reporter", report.reporterName()))
                .resolver(Placeholder.unparsed("reported", report.reportedName()))
                .resolver(Placeholder.unparsed("count_24h", String.valueOf(report.reportedCount24h())))
                .resolver(Placeholder.parsed("priority_badge", lang.priorityBadgeRaw(staffLang, report.priority())))
                .resolver(Placeholder.unparsed("reason", report.reason()))
                .resolver(Placeholder.unparsed("comments", String.valueOf(report.commentsCount())))
                .build();
    }

    // =========================================================================
    //  ACTIONS & LISTENERS
    // =========================================================================

    private void handleReportBookClick(Player staff, Report report, ClickType click, Runnable refresh) {
        if (click == ClickType.LEFT || click == ClickType.SHIFT_LEFT) {
            plugin.playSound(staff, "gui-click");
            openReportDetail(staff, report.id());
        } else if (click == ClickType.MIDDLE) {
            ReportStatus next = report.status().next();
            if (next == ReportStatus.DONE && plugin.isFeatureEnabled("close-reasons")) {
                if (!staff.hasPermission("solarreports.manage")) {
                    plugin.getLanguageManager().send(staff, "chat.no-permission");
                    plugin.playSound(staff, "error");
                    return;
                }
                plugin.playSound(staff, "gui-click");
                openCloseReasonMenu(staff, report);
            } else {
                changeStatus(staff, report, next, refresh);
            }
        } else if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
            deleteReportAction(staff, report, refresh);
        }
    }

    private void changeStatus(Player staff, Report report, ReportStatus newStatus, Runnable refresh) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!staff.hasPermission("solarreports.manage")) {
            lang.send(staff, "chat.no-permission");
            plugin.playSound(staff, "error");
            return;
        }
        plugin.getStorage().updateReportStatus(report.id(), newStatus, staff.getUniqueId(), staff.getName())
                .thenCompose(v -> plugin.getStorage().getReport(report.id()))
                .thenAccept(optUpdated -> Bukkit.getScheduler().runTask(plugin, () -> {
                    plugin.playSound(staff, "status-change");
                    plugin.notifyLocalStaffStatusUpdate(report.id(), newStatus, staff.getName());
                    plugin.getBungeeBridge().broadcastStatusUpdate(staff, report.id(), newStatus, staff.getName());
                    optUpdated.ifPresent(updated -> plugin.getDiscordService().updateReportEmbed(updated));
                    if (refresh != null) refresh.run();
                }))
                .exceptionally(ex -> { handleDbError(staff, ex); return null; });
    }

    private void deleteReportAction(Player staff, Report report, Runnable refresh) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!staff.hasPermission("solarreports.delete")) {
            lang.send(staff, "chat.no-permission");
            plugin.playSound(staff, "error");
            return;
        }
        plugin.getStorage().deleteReport(report.id())
                .thenRun(() -> Bukkit.getScheduler().runTask(plugin, () -> {
                    lang.send(staff, "chat.report-deleted", Placeholder.unparsed("id", String.valueOf(report.id())));
                    plugin.playSound(staff, "status-change");
                    plugin.getDiscordService().deleteReportMessage(report.discordMessageId());
                    if (refresh != null) refresh.run();
                }))
                .exceptionally(ex -> { handleDbError(staff, ex); return null; });
    }

    private void handleTeleportAction(Player staff, String targetName, String targetServer) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!plugin.isFeatureEnabled("teleport")) {
            lang.send(staff, "chat.feature-disabled");
            return;
        }
        if (!staff.hasPermission("solarreports.teleport")) {
            lang.send(staff, "chat.no-permission");
            plugin.playSound(staff, "error");
            return;
        }

        Player localTarget = Bukkit.getPlayerExact(targetName);
        if (localTarget != null && localTarget.isOnline()) {
            staff.closeInventory();
            staff.teleport(localTarget.getLocation());
            lang.send(staff, "chat.teleporting-local", Placeholder.unparsed("target", localTarget.getName()));
            plugin.playSound(staff, "gui-click");
            return;
        }

        String currentServer = plugin.getBungeeBridge().getCurrentServerName();
        if (plugin.getBungeeBridge().isEnabled() && targetServer != null && !targetServer.equalsIgnoreCase(currentServer)) {
            staff.closeInventory();
            lang.send(staff, "chat.teleporting-server",
                    Placeholder.unparsed("server", targetServer),
                    Placeholder.unparsed("target", targetName));
            plugin.getBungeeBridge().connectAndTeleport(staff, targetServer, targetName);
            return;
        }

        lang.send(staff, "chat.target-offline", Placeholder.unparsed("target", targetName));
        plugin.playSound(staff, "error");
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof SolarGui gui)) return;
        event.setCancelled(true);
        if (event.getRawSlot() >= 0 && event.getRawSlot() < event.getInventory().getSize()) {
            gui.handleClick(event);
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof SolarGui) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChatPrompt(AsyncChatEvent event) {
        Player player = event.getPlayer();
        PendingChatPrompt prompt = pendingChatPrompts.remove(player.getUniqueId());
        if (prompt == null) return;

        event.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();

        if (prompt.type() == ChatPromptType.COMMENT) {
            if (text.equalsIgnoreCase("cancel") || text.isEmpty()) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    plugin.getLanguageManager().send(player, "chat.comment-cancelled");
                    openReportDetail(player, prompt.reportId());
                });
                return;
            }
            String trimmed = text.length() > 400 ? text.substring(0, 400) : text;
            plugin.getStorage().addComment(prompt.reportId(), player.getUniqueId(), player.getName(), trimmed)
                    .thenCompose(c -> plugin.getStorage().getReport(prompt.reportId()))
                    .thenAccept(optReport -> Bukkit.getScheduler().runTask(plugin, () -> {
                        plugin.getLanguageManager().send(player, "chat.comment-added",
                                Placeholder.unparsed("id", String.valueOf(prompt.reportId())));
                        plugin.playSound(player, "status-change");
                        optReport.ifPresent(r -> plugin.getDiscordService().updateReportEmbed(r));
                        openReportDetail(player, prompt.reportId());
                    }))
                    .exceptionally(ex -> { handleDbError(player, ex); return null; });
        } else if (prompt.type() == ChatPromptType.CUSTOM_CLOSE_REASON) {
            if (text.equalsIgnoreCase("cancel") || text.isEmpty()) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    plugin.getLanguageManager().send(player, "chat.close-reason-cancelled");
                    openReportDetail(player, prompt.reportId());
                });
                return;
            }
            String trimmed = text.length() > 200 ? text.substring(0, 200) : text;
            plugin.getStorage().getReport(prompt.reportId())
                    .thenAccept(optReport -> {
                        if (optReport.isEmpty()) return;
                        Bukkit.getScheduler().runTask(plugin, () -> closeWithReason(player, optReport.get(), trimmed));
                    })
                    .exceptionally(ex -> { handleDbError(player, ex); return null; });
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        pendingChatPrompts.remove(uuid);
        lastViewState.remove(uuid);
    }
}
