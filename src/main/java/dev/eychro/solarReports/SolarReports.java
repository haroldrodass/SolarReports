package dev.eychro.solarReports;

import dev.eychro.solarReports.bungee.BungeeBridge;
import dev.eychro.solarReports.command.ReportCommand;
import dev.eychro.solarReports.discord.DiscordService;
import dev.eychro.solarReports.gui.GuiManager;
import dev.eychro.solarReports.i18n.LanguageManager;
import dev.eychro.solarReports.model.OffenseType;
import dev.eychro.solarReports.model.ReportPriority;
import dev.eychro.solarReports.model.ReportStatus;
import dev.eychro.solarReports.model.StaffPreferences;
import dev.eychro.solarReports.skin.SkinService;
import dev.eychro.solarReports.storage.StorageManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class SolarReports extends JavaPlugin implements Listener {

    private LanguageManager languageManager;
    private StorageManager storageManager;
    private SkinService skinService;
    private BungeeBridge bungeeBridge;
    private DiscordService discordService;
    private GuiManager guiManager;
    private ReportCommand reportCommand;

    private final Map<UUID, StaffPreferences> preferencesCache = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();

        this.languageManager = new LanguageManager(this);
        this.storageManager = new StorageManager(this);
        try {
            this.storageManager.init();
        } catch (Exception e) {
            getLogger().severe("Failed to initialize database! Disabling SolarReports.");
            e.printStackTrace();
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        this.skinService = new SkinService(this);
        this.bungeeBridge = new BungeeBridge(this);
        this.bungeeBridge.register();

        this.discordService = new DiscordService(this);
        this.discordService.start();

        this.guiManager = new GuiManager(this);

        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(this.guiManager, this);

        this.reportCommand = new ReportCommand(this);
        PluginCommand cmd = getCommand("report");
        if (cmd != null) {
            cmd.setExecutor(this.reportCommand);
            cmd.setTabCompleter(this.reportCommand);
        }

        for (Player p : Bukkit.getOnlinePlayers()) {
            loadPreferences(p.getUniqueId());
        }

        getLogger().info("SolarReports v" + getPluginMeta().getVersion() + " enabled! (MC: "
                + Bukkit.getMinecraftVersion()
                + ", Server: " + bungeeBridge.getCurrentServerName()
                + ", Bungee: " + bungeeBridge.isEnabled()
                + ", SkinsRestorer: " + skinService.isSkinsRestorerAvailable() + ")");
    }

    @Override
    public void onDisable() {
        if (guiManager != null) {
            guiManager.closeAllOpenGuis();
        }
        if (discordService != null) {
            discordService.shutdown();
        }
        if (bungeeBridge != null) {
            bungeeBridge.unregister();
        }
        if (storageManager != null) {
            storageManager.shutdown();
        }
        preferencesCache.clear();
    }

    public void reloadPlugin() {
        reloadConfig();
        languageManager.reload();
        guiManager.reloadDateFormat();
        discordService.reload();
    }

    public boolean isFeatureEnabled(String featureKey) {
        return getConfig().getBoolean("features." + featureKey, true);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        loadPreferences(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        preferencesCache.remove(uuid);
        if (reportCommand != null) {
            reportCommand.clearCooldown(uuid);
        }
    }

    private void loadPreferences(UUID uuid) {
        storageManager.getStaffPreferences(uuid)
                .thenAccept(prefs -> preferencesCache.put(uuid, prefs))
                .exceptionally(ex -> {
                    getLogger().warning("Failed to load preferences for " + uuid + ": " + ex.getMessage());
                    return null;
                });
    }

    public StaffPreferences getCachedPreferences(UUID uuid) {
        return preferencesCache.get(uuid);
    }

    public boolean isNotificationsEnabled(UUID uuid) {
        if (!isFeatureEnabled("notification-toggle")) return true;
        StaffPreferences prefs = preferencesCache.get(uuid);
        return prefs == null || prefs.isNotificationsEnabled();
    }

    public void toggleNotifications(Player staff) {
        StaffPreferences prefs = preferencesCache.computeIfAbsent(
                staff.getUniqueId(), id -> new StaffPreferences(id, true, null));
        boolean next = !prefs.isNotificationsEnabled();
        prefs.setNotificationsEnabled(next);
        storageManager.saveStaffPreferences(prefs);

        languageManager.send(staff, next ? "chat.toggle-on" : "chat.toggle-off");
        playSound(staff, "gui-click");
    }

    public void setPlayerLanguage(Player player, String langCode) {
        StaffPreferences prefs = preferencesCache.computeIfAbsent(
                player.getUniqueId(), id -> new StaffPreferences(id, true, null));
        prefs.setLanguage(langCode);
        storageManager.saveStaffPreferences(prefs);
    }

    public ReportPriority resolveReporterPriority(Player reporter) {
        if (!isFeatureEnabled("priorities")) {
            return ReportPriority.NORMAL;
        }
        if (getConfig().getBoolean("reports.priority.auto-assign-by-permission", true)) {
            if (reporter.hasPermission("solarreports.priority.urgent")) return ReportPriority.URGENT;
            if (reporter.hasPermission("solarreports.priority.high")) return ReportPriority.HIGH;
            if (reporter.hasPermission("solarreports.priority.low")) return ReportPriority.LOW;
            if (reporter.hasPermission("solarreports.priority.normal")) return ReportPriority.NORMAL;
        }
        return ReportPriority.fromString(getConfig().getString("reports.priority.default", "NORMAL"));
    }

    public ReportPriority computeEscalatedPriority(int count24h) {
        if (!isFeatureEnabled("priorities") || !getConfig().getBoolean("reports.escalation.enabled", true)) {
            return ReportPriority.NORMAL;
        }
        int high = getConfig().getInt("reports.escalation.high-threshold", 3);
        int urgent = getConfig().getInt("reports.escalation.urgent-threshold", 5);
        return ReportPriority.fromCount(count24h, high, urgent);
    }

    public void notifyLocalStaffNewReport(int id, String reporter, String reported,
                                          String reason, String server, int count24h,
                                          ReportPriority priority, OffenseType offense) {
        if (!isFeatureEnabled("chat-alerts")) return;
        boolean clickable = isFeatureEnabled("clickable-chat-alerts") && isFeatureEnabled("staff-gui");

        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (!staff.hasPermission("solarreports.notify")) continue;
            if (!isNotificationsEnabled(staff.getUniqueId())) continue;

            String staffLang = languageManager.resolveLanguage(staff);
            String alertRaw = languageManager.raw(staffLang, "chat.alert");
            if (alertRaw == null || alertRaw.isBlank()) continue;

            Component alert = languageManager.componentByLang(staffLang, "chat.alert",
                    Placeholder.unparsed("reporter", reporter),
                    Placeholder.unparsed("reported", reported),
                    Placeholder.unparsed("reason", reason),
                    Placeholder.unparsed("server", server),
                    Placeholder.unparsed("count_24h", String.valueOf(count24h)),
                    Placeholder.parsed("priority", languageManager.priorityRaw(staffLang, priority)),
                    Placeholder.unparsed("offense", languageManager.offenseLabel(staffLang, offense)),
                    Placeholder.unparsed("id", String.valueOf(id)));

            if (clickable) {
                String hoverRaw = languageManager.raw(staffLang, "chat.alert-hover");
                if (hoverRaw != null && !hoverRaw.isBlank()) {
                    Component hover = languageManager.componentByLang(staffLang, "chat.alert-hover",
                            Placeholder.unparsed("server", server),
                            Placeholder.unparsed("count_24h", String.valueOf(count24h)),
                            Placeholder.parsed("priority", languageManager.priorityRaw(staffLang, priority)),
                            Placeholder.parsed("priority_badge", languageManager.priorityBadgeRaw(staffLang, priority)),
                            Placeholder.unparsed("offense", languageManager.offenseLabel(staffLang, offense)),
                            Placeholder.unparsed("id", String.valueOf(id)));
                    alert = alert.hoverEvent(HoverEvent.showText(hover));
                }
                alert = alert.clickEvent(ClickEvent.runCommand("/report inspect " + id));
            }

            staff.sendMessage(alert);
            playSound(staff, "new-report");
        }
    }

    public void notifyLocalStaffStatusUpdate(int id, ReportStatus status, String handler) {
        if (!isFeatureEnabled("notify-status-updates")) return;
        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (!staff.hasPermission("solarreports.notify")) continue;
            if (!isNotificationsEnabled(staff.getUniqueId())) continue;

            String staffLang = languageManager.resolveLanguage(staff);
            languageManager.send(staff, "chat.status-updated",
                    Placeholder.unparsed("id", String.valueOf(id)),
                    Placeholder.parsed("status", languageManager.statusRaw(staffLang, status)),
                    Placeholder.unparsed("handler", handler));
        }
    }

    public void playSound(Player player, String configKey) {
        if (!getConfig().getBoolean("sounds.enabled", true)) return;
        String soundName = getConfig().getString("sounds." + configKey, "").trim();
        if (soundName.isBlank()) return;

        NamespacedKey key = NamespacedKey.fromString(soundName.toLowerCase(Locale.ROOT));
        Sound sound = key != null ? Registry.SOUNDS.get(key) : null;
        if (sound != null) {
            player.playSound(player.getLocation(), sound, 0.7f, 1.1f);
        }
    }

    public LanguageManager getLanguageManager() {
        return languageManager;
    }

    public StorageManager getStorage() {
        return storageManager;
    }

    public SkinService getSkinService() {
        return skinService;
    }

    public BungeeBridge getBungeeBridge() {
        return bungeeBridge;
    }

    public DiscordService getDiscordService() {
        return discordService;
    }

    public GuiManager getGuiManager() {
        return guiManager;
    }
}
