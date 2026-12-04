package dev.eychro.solarReports.bungee;

import com.google.common.io.ByteArrayDataInput;
import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import dev.eychro.solarReports.SolarReports;
import dev.eychro.solarReports.model.OffenseType;
import dev.eychro.solarReports.model.Report;
import dev.eychro.solarReports.model.ReportPriority;
import dev.eychro.solarReports.model.ReportStatus;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.jetbrains.annotations.NotNull;

import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles cross-server BungeeCord / Velocity (bungee-plugin-message-channel) communication:
 * - Auto-detects current server name
 * - Syncs global online player list for /report tab-completion
 * - Broadcasts new reports & status updates to all staff across all servers
 * - Handles cross-server staff teleportation to reported players
 */
public class BungeeBridge implements PluginMessageListener, Listener {

    private static final String BUNGEE_CHANNEL = "BungeeCord";
    private static final String SUBCHANNEL = "SolarReports";

    private final SolarReports plugin;
    private final boolean enabled;
    private volatile String currentServerName;
    private final Set<String> globalOnlinePlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, String> pendingCrossTeleports = new ConcurrentHashMap<>();

    public BungeeBridge(SolarReports plugin) {
        this.plugin = plugin;
        this.enabled = plugin.getConfig().getBoolean("bungee.enabled", true);
        this.currentServerName = plugin.getConfig().getString("server-name", "Server");
    }

    public void register() {
        if (!enabled) return;
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, BUNGEE_CHANNEL);
        Bukkit.getMessenger().registerIncomingPluginChannel(plugin, BUNGEE_CHANNEL, this);
        Bukkit.getPluginManager().registerEvents(this, plugin);

        // Periodically refresh global player list for cross-server tab-complete
        Bukkit.getScheduler().runTaskTimer(plugin, this::requestGlobalPlayerList, 40L, 200L);
    }

    public void unregister() {
        if (!enabled) return;
        Bukkit.getMessenger().unregisterOutgoingPluginChannel(plugin, BUNGEE_CHANNEL);
        Bukkit.getMessenger().unregisterIncomingPluginChannel(plugin, BUNGEE_CHANNEL, this);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String getCurrentServerName() {
        return currentServerName;
    }

    public Set<String> getGlobalOnlinePlayers() {
        return Collections.unmodifiableSet(globalOnlinePlayers);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();

        // Request server name & global list shortly after join
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            requestServerName(player);
            requestGlobalPlayerList();

            // Complete pending cross-server teleport if this staff member just arrived
            String targetName = pendingCrossTeleports.remove(player.getUniqueId());
            if (targetName != null) {
                Player target = Bukkit.getPlayerExact(targetName);
                if (target != null) {
                    player.teleport(target.getLocation());
                }
            }
        }, 15L);
    }

    private void requestServerName(Player carrier) {
        if (!enabled || carrier == null) return;
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF("GetServer");
        carrier.sendPluginMessage(plugin, BUNGEE_CHANNEL, out.toByteArray());
    }

    public void requestGlobalPlayerList() {
        if (!enabled) return;
        Player carrier = Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
        if (carrier == null) return;
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF("PlayerList");
        out.writeUTF("ALL");
        carrier.sendPluginMessage(plugin, BUNGEE_CHANNEL, out.toByteArray());
    }

    public void broadcastNewReport(Player carrier, Report report) {
        if (!enabled) return;
        Player sender = carrier != null ? carrier : Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
        if (sender == null) return;

        try {
            ByteArrayOutputStream payloadBytes = new ByteArrayOutputStream();
            DataOutputStream payload = new DataOutputStream(payloadBytes);
            payload.writeUTF("NEW_REPORT");
            payload.writeInt(report.id());
            payload.writeUTF(report.reporterName());
            payload.writeUTF(report.reportedName());
            payload.writeUTF(report.reason());
            payload.writeUTF(report.serverName());
            payload.writeInt(report.reportedCount24h());
            payload.writeUTF(report.priority().name());
            payload.writeUTF(report.offenseType().name());

            sendForward(sender, "ALL", payloadBytes.toByteArray());
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to serialize BungeeCord report packet: " + e.getMessage());
        }
    }

    public void broadcastStatusUpdate(Player carrier, int reportId, ReportStatus status, String handlerName) {
        if (!enabled) return;
        Player sender = carrier != null ? carrier : Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
        if (sender == null) return;

        try {
            ByteArrayOutputStream payloadBytes = new ByteArrayOutputStream();
            DataOutputStream payload = new DataOutputStream(payloadBytes);
            payload.writeUTF("STATUS_UPDATE");
            payload.writeInt(reportId);
            payload.writeUTF(status.name());
            payload.writeUTF(handlerName != null ? handlerName : "Staff");

            sendForward(sender, "ALL", payloadBytes.toByteArray());
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to serialize BungeeCord status packet: " + e.getMessage());
        }
    }

    public void connectAndTeleport(Player staff, String targetServer, String targetPlayerName) {
        if (!enabled) return;
        try {
            // Tell target server to teleport this staff member once they arrive
            ByteArrayOutputStream payloadBytes = new ByteArrayOutputStream();
            DataOutputStream payload = new DataOutputStream(payloadBytes);
            payload.writeUTF("PENDING_TP");
            payload.writeUTF(staff.getUniqueId().toString());
            payload.writeUTF(targetPlayerName);
            sendForward(staff, targetServer, payloadBytes.toByteArray());

            // Connect staff to target server
            ByteArrayDataOutput out = ByteStreams.newDataOutput();
            out.writeUTF("Connect");
            out.writeUTF(targetServer);
            staff.sendPluginMessage(plugin, BUNGEE_CHANNEL, out.toByteArray());
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to send cross-server teleport: " + e.getMessage());
        }
    }

    private void sendForward(Player carrier, String target, byte[] data) {
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF("Forward");
        out.writeUTF(target);
        out.writeUTF(SUBCHANNEL);
        out.writeShort(data.length);
        out.write(data);
        carrier.sendPluginMessage(plugin, BUNGEE_CHANNEL, out.toByteArray());
    }

    @Override
    public void onPluginMessageReceived(@NotNull String channel, @NotNull Player player, byte @NotNull [] message) {
        if (!BUNGEE_CHANNEL.equals(channel)) return;

        ByteArrayDataInput in = ByteStreams.newDataInput(message);
        String sub = in.readUTF();

        switch (sub) {
            case "GetServer" -> {
                String detected = in.readUTF();
                if (detected != null && !detected.isBlank()) {
                    this.currentServerName = detected;
                }
            }
            case "PlayerList" -> {
                String server = in.readUTF();
                if ("ALL".equalsIgnoreCase(server)) {
                    String csv = in.readUTF();
                    globalOnlinePlayers.clear();
                    if (!csv.isBlank()) {
                        for (String name : csv.split(", ")) {
                            if (!name.isBlank()) {
                                globalOnlinePlayers.add(name.trim());
                            }
                        }
                    }
                }
            }
            case SUBCHANNEL -> {
                short len = in.readShort();
                byte[] payloadBytes = new byte[len];
                in.readFully(payloadBytes);
                handleForwardedPayload(payloadBytes);
            }
            default -> {
            }
        }
    }

    private void handleForwardedPayload(byte[] payloadBytes) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payloadBytes))) {
            String type = in.readUTF();
            switch (type) {
                case "NEW_REPORT" -> {
                    int id = in.readInt();
                    String reporter = in.readUTF();
                    String reported = in.readUTF();
                    String reason = in.readUTF();
                    String server = in.readUTF();
                    int count24h = in.readInt();
                    ReportPriority priority = in.available() > 0
                            ? ReportPriority.fromString(in.readUTF())
                            : plugin.computeEscalatedPriority(count24h);
                    OffenseType offense = in.available() > 0
                            ? OffenseType.fromString(in.readUTF())
                            : OffenseType.OTHER;
                    Bukkit.getScheduler().runTask(plugin, () ->
                            plugin.notifyLocalStaffNewReport(id, reporter, reported, reason, server, count24h, priority, offense));
                }
                case "STATUS_UPDATE" -> {
                    int id = in.readInt();
                    ReportStatus status = ReportStatus.fromString(in.readUTF());
                    String handler = in.readUTF();
                    Bukkit.getScheduler().runTask(plugin, () ->
                            plugin.notifyLocalStaffStatusUpdate(id, status, handler));
                }
                case "PENDING_TP" -> {
                    UUID staffUuid = UUID.fromString(in.readUTF());
                    String targetName = in.readUTF();
                    pendingCrossTeleports.put(staffUuid, targetName);
                    // Expire after 20 seconds if staff never arrives
                    Bukkit.getScheduler().runTaskLater(plugin, () -> pendingCrossTeleports.remove(staffUuid), 400L);
                }
                default -> {
                }
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Malformed SolarReports BungeeCord packet: " + e.getMessage());
        }
    }
}
