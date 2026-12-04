package dev.eychro.solarReports.command;

import dev.eychro.solarReports.SolarReports;
import dev.eychro.solarReports.i18n.LanguageManager;
import dev.eychro.solarReports.model.OffenseType;
import dev.eychro.solarReports.model.ReportPriority;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ReportCommand implements CommandExecutor, TabCompleter {

    private final SolarReports plugin;
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();

    public ReportCommand(SolarReports plugin) {
        this.plugin = plugin;
    }

    public void clearCooldown(UUID uuid) {
        cooldowns.remove(uuid);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        LanguageManager lang = plugin.getLanguageManager();

        // /report (no args) -> Staff opens Reports GUI; normal players see usage
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                lang.send(sender, "chat.player-only");
                return true;
            }
            if (player.hasPermission("solarreports.staff") && plugin.isFeatureEnabled("staff-gui")) {
                plugin.playSound(player, "gui-click");
                plugin.getGuiManager().openMainGui(player);
            } else {
                lang.send(player, "chat.usage");
            }
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);

        // /report reload
        if (sub.equals("reload") && args.length == 1) {
            if (!sender.hasPermission("solarreports.admin")) {
                lang.send(sender, "chat.no-permission");
                return true;
            }
            plugin.reloadPlugin();
            lang.send(sender, "chat.reloaded");
            return true;
        }

        // /report toggle
        if (sub.equals("toggle") && args.length == 1) {
            if (!(sender instanceof Player player)) {
                lang.send(sender, "chat.player-only");
                return true;
            }
            if (!plugin.isFeatureEnabled("notification-toggle")) {
                lang.send(player, "chat.feature-disabled");
                return true;
            }
            if (!player.hasPermission("solarreports.toggle")) {
                lang.send(player, "chat.no-permission");
                plugin.playSound(player, "error");
                return true;
            }
            plugin.toggleNotifications(player);
            return true;
        }

        // /report lang <es|en|pt|fr>
        if (sub.equals("lang") || sub.equals("language")) {
            if (!(sender instanceof Player player)) {
                lang.send(sender, "chat.player-only");
                return true;
            }
            if (!plugin.isFeatureEnabled("language-selector")) {
                lang.send(player, "chat.feature-disabled");
                return true;
            }
            if (args.length < 2) {
                lang.send(player, "chat.lang-usage");
                return true;
            }
            String chosen = args[1].toLowerCase(Locale.ROOT);
            if (!LanguageManager.SUPPORTED_LANGUAGES.contains(chosen)) {
                lang.send(player, "chat.lang-usage");
                return true;
            }
            plugin.setPlayerLanguage(player, chosen);
            lang.send(player, "chat.lang-changed", Placeholder.unparsed("lang", chosen.toUpperCase(Locale.ROOT)));
            return true;
        }

        // /report inspect <id> (also triggered by clicking chat notification)
        if (sub.equals("inspect") && args.length == 2) {
            if (!(sender instanceof Player player)) {
                lang.send(sender, "chat.player-only");
                return true;
            }
            if (!plugin.isFeatureEnabled("staff-gui")) {
                lang.send(player, "chat.feature-disabled");
                return true;
            }
            if (!player.hasPermission("solarreports.staff")) {
                lang.send(player, "chat.no-permission");
                return true;
            }
            try {
                int id = Integer.parseInt(args[1]);
                plugin.getGuiManager().openReportDetail(player, id);
            } catch (NumberFormatException e) {
                lang.send(player, "chat.report-not-found", Placeholder.unparsed("id", args[1]));
            }
            return true;
        }

        // /report history [player]
        if (sub.equals("history") && (args.length == 1 || args.length == 2) && sender.hasPermission("solarreports.staff")) {
            if (!(sender instanceof Player player)) {
                lang.send(sender, "chat.player-only");
                return true;
            }
            if (args.length < 2) {
                lang.send(player, "chat.history-usage");
                return true;
            }
            String targetName = args[1];
            plugin.getStorage().getPlayerSummaryByName(targetName).thenAccept(opt ->
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (!player.isOnline()) return;
                        if (opt.isPresent()) {
                            plugin.getGuiManager().openUserManagement(player, opt.get().reportedUuid());
                            return;
                        }
                        // Distinguish between "player exists but has 0 reports" vs "unknown player"
                        Player online = Bukkit.getPlayerExact(targetName);
                        boolean knownGlobal = plugin.getBungeeBridge().getGlobalOnlinePlayers().stream()
                                .anyMatch(n -> n.equalsIgnoreCase(targetName));
                        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(targetName);
                        if (online != null || knownGlobal || cached != null) {
                            String displayName = online != null ? online.getName()
                                    : (cached != null && cached.getName() != null ? cached.getName() : targetName);
                            lang.send(player, "chat.no-history", Placeholder.unparsed("target", displayName));
                        } else {
                            lang.send(player, "chat.player-not-found", Placeholder.unparsed("target", targetName));
                        }
                    }))
                    .exceptionally(ex -> {
                        plugin.getLogger().warning("Failed to query player history: " + ex.getMessage());
                        Bukkit.getScheduler().runTask(plugin, () -> lang.send(player, "chat.db-error"));
                        return null;
                    });
            return true;
        }

        // /report <player> <reason...>
        if (!(sender instanceof Player reporter)) {
            lang.send(sender, "chat.player-only");
            return true;
        }
        if (!reporter.hasPermission("solarreports.report")) {
            lang.send(reporter, "chat.no-permission");
            plugin.playSound(reporter, "error");
            return true;
        }
        if (args.length < 2) {
            lang.send(reporter, "chat.usage");
            return true;
        }

        String targetInput = args[0];
        String reason = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim();

        int minLen = plugin.getConfig().getInt("reports.min-reason-length", 3);
        int maxLen = plugin.getConfig().getInt("reports.max-reason-length", 120);
        if (reason.length() < minLen) {
            lang.send(reporter, "chat.reason-too-short", Placeholder.unparsed("min", String.valueOf(minLen)));
            plugin.playSound(reporter, "error");
            return true;
        }
        if (reason.length() > maxLen) {
            lang.send(reporter, "chat.reason-too-long", Placeholder.unparsed("max", String.valueOf(maxLen)));
            plugin.playSound(reporter, "error");
            return true;
        }

        // Resolve target (local online -> global Bungee online -> cached offline)
        Player localTarget = Bukkit.getPlayerExact(targetInput);
        UUID targetUuid;
        String targetName;

        if (localTarget != null) {
            targetUuid = localTarget.getUniqueId();
            targetName = localTarget.getName();
            if (plugin.getConfig().getBoolean("reports.protect-bypass-players", false)
                    && localTarget.hasPermission("solarreports.bypass")
                    && !reporter.hasPermission("solarreports.admin")) {
                lang.send(reporter, "chat.player-protected");
                plugin.playSound(reporter, "error");
                return true;
            }
        } else if (plugin.isFeatureEnabled("allow-offline-reports")) {
            String matchedGlobal = plugin.getBungeeBridge().getGlobalOnlinePlayers().stream()
                    .filter(n -> n.equalsIgnoreCase(targetInput))
                    .findFirst()
                    .orElse(null);

            OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(matchedGlobal != null ? matchedGlobal : targetInput);
            if (cached != null) {
                targetUuid = cached.getUniqueId();
                targetName = cached.getName() != null ? cached.getName() : targetInput;
            } else if (matchedGlobal != null) {
                targetName = matchedGlobal;
                targetUuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + targetName).getBytes(StandardCharsets.UTF_8));
            } else {
                lang.send(reporter, "chat.player-not-found", Placeholder.unparsed("target", targetInput));
                plugin.playSound(reporter, "error");
                return true;
            }
        } else {
            lang.send(reporter, "chat.player-not-found", Placeholder.unparsed("target", targetInput));
            plugin.playSound(reporter, "error");
            return true;
        }

        // Self-report check
        if (!plugin.getConfig().getBoolean("reports.allow-self-report", false)
                && reporter.getUniqueId().equals(targetUuid)) {
            lang.send(reporter, "chat.self-report");
            plugin.playSound(reporter, "error");
            return true;
        }

        // Cooldown check
        if (plugin.isFeatureEnabled("cooldown") && !reporter.hasPermission("solarreports.bypass")) {
            long cooldownSec = plugin.getConfig().getLong("reports.cooldown-seconds", 60);
            if (cooldownSec > 0) {
                long cooldownMs = cooldownSec * 1000L;
                Long lastUsed = cooldowns.get(reporter.getUniqueId());
                long now = System.currentTimeMillis();
                if (lastUsed != null && (now - lastUsed) < cooldownMs) {
                    long remaining = (cooldownMs - (now - lastUsed) + 999) / 1000;
                    lang.send(reporter, "chat.cooldown", Placeholder.unparsed("seconds", String.valueOf(remaining)));
                    plugin.playSound(reporter, "error");
                    return true;
                }
            }
        }

        boolean checkDuplicate = plugin.isFeatureEnabled("duplicate-protection") && !reporter.hasPermission("solarreports.bypass");
        long duplicateWindow = plugin.getConfig().getLong("reports.duplicate-window-seconds", 300);
        String serverName = plugin.getBungeeBridge().getCurrentServerName();

        java.util.concurrent.CompletableFuture<Boolean> dupCheck = (checkDuplicate && duplicateWindow > 0)
                ? plugin.getStorage().hasRecentDuplicate(reporter.getUniqueId(), targetUuid, duplicateWindow)
                : java.util.concurrent.CompletableFuture.completedFuture(false);

        dupCheck.thenAccept(isDuplicate -> {
            if (isDuplicate) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    lang.send(reporter, "chat.duplicate", Placeholder.unparsed("target", targetName));
                    plugin.playSound(reporter, "error");
                });
                return;
            }

            OffenseType offenseType = OffenseType.classify(reason,
                    plugin.getConfig().getConfigurationSection("reports.offense-categories"));
            ReportPriority basePriority = plugin.resolveReporterPriority(reporter);

            plugin.getStorage().createReport(
                    reporter.getUniqueId(), reporter.getName(),
                    targetUuid, targetName, reason, offenseType, basePriority, serverName
            ).thenAccept(report -> Bukkit.getScheduler().runTask(plugin, () -> {
                cooldowns.put(reporter.getUniqueId(), System.currentTimeMillis());

                lang.send(reporter, "chat.report-sent",
                        Placeholder.unparsed("reported", report.reportedName()),
                        Placeholder.unparsed("id", String.valueOf(report.id())));
                plugin.playSound(reporter, "status-change");

                plugin.notifyLocalStaffNewReport(
                        report.id(), report.reporterName(), report.reportedName(),
                        report.reason(), report.serverName(), report.reportedCount24h(),
                        report.priority(), report.offenseType());

                plugin.getBungeeBridge().broadcastNewReport(reporter, report);
                plugin.getDiscordService().sendNewReport(report);
            })).exceptionally(ex -> {
                plugin.getLogger().warning("Failed to create report: " + ex.getMessage());
                Bukkit.getScheduler().runTask(plugin, () -> lang.send(reporter, "chat.db-error"));
                return null;
            });
        }).exceptionally(ex -> {
            plugin.getLogger().warning("Failed to check duplicate report: " + ex.getMessage());
            Bukkit.getScheduler().runTask(plugin, () -> lang.send(reporter, "chat.db-error"));
            return null;
        });

        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            Set<String> suggestions = new LinkedHashSet<>();

            if (plugin.isFeatureEnabled("notification-toggle") && sender.hasPermission("solarreports.toggle")) {
                suggestions.add("toggle");
            }
            if (sender.hasPermission("solarreports.staff")) {
                suggestions.add("history");
            }
            if (sender.hasPermission("solarreports.admin")) {
                suggestions.add("reload");
            }
            if (plugin.isFeatureEnabled("language-selector")) {
                suggestions.add("lang");
            }

            for (Player p : Bukkit.getOnlinePlayers()) {
                suggestions.add(p.getName());
            }
            if (plugin.isFeatureEnabled("allow-offline-reports")) {
                suggestions.addAll(plugin.getBungeeBridge().getGlobalOnlinePlayers());
            }

            return suggestions.stream()
                    .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
        }

        if (args.length == 2) {
            String first = args[0].toLowerCase(Locale.ROOT);
            String prefix = args[1].toLowerCase(Locale.ROOT);

            if ((first.equals("lang") || first.equals("language")) && plugin.isFeatureEnabled("language-selector")) {
                return LanguageManager.SUPPORTED_LANGUAGES.stream()
                        .filter(l -> l.startsWith(prefix))
                        .toList();
            }

            if (first.equals("history") && sender.hasPermission("solarreports.staff")) {
                Set<String> players = new LinkedHashSet<>();
                for (Player p : Bukkit.getOnlinePlayers()) players.add(p.getName());
                players.addAll(plugin.getBungeeBridge().getGlobalOnlinePlayers());
                return players.stream()
                        .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix))
                        .sorted(String.CASE_INSENSITIVE_ORDER)
                        .toList();
            }

            if (plugin.isFeatureEnabled("preset-reasons-tab")) {
                return plugin.getConfig().getStringList("reports.preset-reasons").stream()
                        .filter(r -> r.toLowerCase(Locale.ROOT).startsWith(prefix))
                        .toList();
            }
        }

        return Collections.emptyList();
    }
}
