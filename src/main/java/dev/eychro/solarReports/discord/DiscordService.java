package dev.eychro.solarReports.discord;

import dev.eychro.solarReports.SolarReports;
import dev.eychro.solarReports.i18n.LanguageManager;
import dev.eychro.solarReports.model.Report;
import dev.eychro.solarReports.model.ReportStatus;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.components.ActionRow;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;

import java.awt.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Unified, fully customizable Discord integration supporting:
 * 1. Lightweight Webhook mode (zero bot setup, rich embeds via java.net.http.HttpClient)
 * 2. Interactive Bot mode (JDA 5) with toggleable localized action buttons
 */
public class DiscordService extends ListenerAdapter {

    private final SolarReports plugin;
    private final HttpClient httpClient = HttpClient.newHttpClient();

    private String discordLang = "es";
    private boolean webhookEnabled;
    private String webhookUrl;
    private String webhookUsername;
    private String webhookAvatarUrl;

    private boolean botEnabled;
    private boolean buttonsEnabled;
    private String botToken;
    private String channelId;
    private String staffRoleId;
    private String footerText;
    private JDA jda;

    public DiscordService(SolarReports plugin) {
        this.plugin = plugin;
    }

    public void start() {
        loadConfig();
        connectBotIfEnabled();
    }

    public void reload() {
        String prevToken = this.botToken;
        boolean wasEnabled = this.botEnabled;
        loadConfig();
        if (wasEnabled && (!botEnabled || !String.valueOf(prevToken).equals(botToken))) {
            shutdown();
        }
        if (botEnabled && jda == null) {
            connectBotIfEnabled();
        }
    }

    private void connectBotIfEnabled() {
        if (botEnabled && botToken != null && !botToken.isBlank() && !botToken.equals("YOUR_BOT_TOKEN")) {
            CompletableFuture.runAsync(() -> {
                try {
                    jda = JDABuilder.createLight(botToken)
                            .addEventListeners(this)
                            .build();
                    jda.awaitReady();
                    plugin.getLogger().info("Discord Bot connected! Interactive report buttons: " + buttonsEnabled);
                } catch (Throwable t) {
                    plugin.getLogger().warning("Failed to start Discord Bot: " + t.getMessage());
                    jda = null;
                }
            });
        }
    }

    public void loadConfig() {
        discordLang = plugin.getConfig().getString("discord.language",
                plugin.getConfig().getString("language.default", "es")).toLowerCase(Locale.ROOT);
        if (!LanguageManager.SUPPORTED_LANGUAGES.contains(discordLang)) {
            discordLang = "en";
        }

        webhookEnabled = plugin.getConfig().getBoolean("discord.webhook.enabled", false);
        webhookUrl = plugin.getConfig().getString("discord.webhook.url", "");
        webhookUsername = plugin.getConfig().getString("discord.webhook.username", "SolarReports");
        webhookAvatarUrl = plugin.getConfig().getString("discord.webhook.avatar-url", "");

        botEnabled = plugin.getConfig().getBoolean("discord.bot.enabled", false);
        buttonsEnabled = plugin.getConfig().getBoolean("discord.bot.buttons-enabled", true);
        botToken = plugin.getConfig().getString("discord.bot.token", "");
        channelId = plugin.getConfig().getString("discord.bot.channel-id", "");
        staffRoleId = plugin.getConfig().getString("discord.bot.staff-role-id", "");
        footerText = plugin.getConfig().getString("discord.bot.footer-text", "SolarReports");
    }

    public void shutdown() {
        if (jda != null) {
            jda.shutdownNow();
            jda = null;
        }
    }

    private String msg(String key) {
        return plugin.getLanguageManager().raw(discordLang, "discord." + key);
    }

    public void sendNewReport(Report report) {
        if (botEnabled && jda != null && channelId != null && !channelId.isBlank()) {
            sendBotReport(report);
        } else if (webhookEnabled && webhookUrl != null && !webhookUrl.isBlank() && !webhookUrl.contains("YOUR_ID")) {
            sendWebhookReport(report);
        }
    }

    public void updateReportEmbed(Report report) {
        if (!botEnabled || jda == null || report.discordMessageId() == null || report.discordMessageId().isBlank()) {
            return;
        }
        TextChannel channel = jda.getTextChannelById(channelId);
        if (channel == null) return;

        channel.retrieveMessageById(report.discordMessageId()).queue(msgObj -> {
            var edit = msgObj.editMessageEmbeds(buildBotEmbed(report));
            if (buttonsEnabled) {
                edit.setComponents(buildActionRows(report.id(), report.status()));
            } else {
                edit.setComponents(Collections.emptyList());
            }
            edit.queue(null, err -> {});
        }, err -> {});
    }

    public void deleteReportMessage(String discordMessageId) {
        if (!botEnabled || jda == null || discordMessageId == null || discordMessageId.isBlank()) {
            return;
        }
        TextChannel channel = jda.getTextChannelById(channelId);
        if (channel == null) return;
        channel.deleteMessageById(discordMessageId).queue(null, err -> {});
    }

    private void sendBotReport(Report report) {
        TextChannel channel = jda.getTextChannelById(channelId);
        if (channel == null) {
            plugin.getLogger().warning("Discord bot channel ID not found: " + channelId);
            return;
        }
        var action = channel.sendMessageEmbeds(buildBotEmbed(report));
        if (buttonsEnabled) {
            action.setComponents(buildActionRows(report.id(), report.status()));
        }
        action.queue(sent -> plugin.getStorage().updateDiscordMessageId(report.id(), sent.getId()),
                err -> plugin.getLogger().warning("Failed to send Discord report: " + err.getMessage()));
    }

    private MessageEmbed buildBotEmbed(Report report) {
        LanguageManager lang = plugin.getLanguageManager();
        String title = msg("embed-title")
                .replace("<id>", String.valueOf(report.id()))
                .replace("<status>", report.status().name());

        EmbedBuilder eb = new EmbedBuilder();
        eb.setAuthor(footerText);
        eb.setTitle(title);
        eb.setColor(new Color(report.status().getDiscordColor()));
        eb.setThumbnail("https://mc-heads.net/avatar/" + report.reportedName() + "/64");
        eb.addField(msg("field-reporter"), report.reporterName(), true);
        eb.addField(msg("field-reported"), report.reportedName(), true);
        eb.addField(msg("field-server"), report.serverName(), true);
        if (plugin.isFeatureEnabled("priorities")) {
            eb.addField(msg("field-priority"), report.priority().name(), true);
        }
        eb.addField(msg("field-offense"), lang.offenseLabel(discordLang, report.offenseType()), true);
        eb.addField(msg("field-count-24h"), String.valueOf(report.reportedCount24h()), true);
        if (plugin.isFeatureEnabled("comments")) {
            eb.addField(msg("field-comments"), String.valueOf(report.commentsCount()), true);
        }
        eb.addField(msg("field-handler"), report.displayHandler(), true);
        eb.addField(msg("field-reason"), report.reason(), false);
        if (report.closeReason() != null && !report.closeReason().isBlank()) {
            eb.addField(msg("field-close-reason"), report.closeReason(), false);
        }
        eb.setFooter(footerText);
        eb.setTimestamp(Instant.ofEpochMilli(report.createdAt()));
        return eb.build();
    }

    private List<ActionRow> buildActionRows(int reportId, ReportStatus current) {
        Button waiting = Button.primary("sr:WAITING:" + reportId, msg("btn-waiting"))
                .withEmoji(Emoji.fromUnicode("🟠"))
                .withDisabled(current == ReportStatus.WAITING);
        Button progress = Button.primary("sr:IN_PROGRESS:" + reportId, msg("btn-progress"))
                .withEmoji(Emoji.fromUnicode("🟡"))
                .withDisabled(current == ReportStatus.IN_PROGRESS);

        Button done = Button.success("sr:DONE:" + reportId, msg("btn-done"))
                .withEmoji(Emoji.fromUnicode("🟢"))
                .withDisabled(current == ReportStatus.DONE);
        Button archive = Button.secondary("sr:ARCHIVED:" + reportId, msg("btn-archive"))
                .withEmoji(Emoji.fromUnicode("📁"))
                .withDisabled(current == ReportStatus.ARCHIVED);
        Button delete = Button.danger("sr:DELETE:" + reportId, msg("btn-delete"))
                .withEmoji(Emoji.fromUnicode("🗑"));

        return List.of(ActionRow.of(waiting, progress), ActionRow.of(done, archive, delete));
    }

    @Override
    public void onButtonInteraction(@NotNull ButtonInteractionEvent event) {
        String id = event.getComponentId();
        if (!id.startsWith("sr:")) return;

        if (staffRoleId != null && !staffRoleId.isBlank()) {
            Member member = event.getMember();
            boolean hasRole = member != null && member.getRoles().stream()
                    .anyMatch(r -> r.getId().equals(staffRoleId));
            if (!hasRole) {
                event.reply(msg("reply-no-permission")).setEphemeral(true).queue();
                return;
            }
        }

        String[] parts = id.split(":");
        if (parts.length != 3) return;
        String action = parts[1];
        int reportId;
        try {
            reportId = Integer.parseInt(parts[2]);
        } catch (NumberFormatException e) {
            return;
        }

        String discordUser = event.getUser().getName() + " (Discord)";

        if ("DELETE".equals(action)) {
            // Reply FIRST before deleting the original message so Discord doesn't throw Unknown Message
            String replyText = msg("reply-deleted").replace("<id>", String.valueOf(reportId));
            event.reply(replyText).setEphemeral(true).queue(
                    ok -> plugin.getStorage().deleteReport(reportId).thenRun(() ->
                            event.getMessage().delete().queue(null, err -> {})),
                    err -> {}
            );
            return;
        }

        ReportStatus newStatus = ReportStatus.fromString(action);
        event.deferEdit().queue();

        CompletableFuture<Void> updateFuture;
        if (newStatus == ReportStatus.DONE) {
            String verifiedReason = plugin.getLanguageManager().raw(discordLang, "close-reason.VERIFIED") + " (Discord)";
            updateFuture = plugin.getStorage().closeReportWithReason(reportId, verifiedReason, null, discordUser);
        } else {
            updateFuture = plugin.getStorage().updateReportStatus(reportId, newStatus, null, discordUser);
        }

        updateFuture.thenCompose(v -> plugin.getStorage().getReport(reportId))
                .thenAccept(optReport -> {
                    if (optReport.isEmpty()) return;
                    Report updated = optReport.get();
                    var edit = event.getHook().editOriginalEmbeds(buildBotEmbed(updated));
                    if (buttonsEnabled) {
                        edit.setComponents(buildActionRows(updated.id(), updated.status()));
                    }
                    edit.queue(null, err -> {});

                    Bukkit.getScheduler().runTask(plugin, () -> {
                        plugin.notifyLocalStaffStatusUpdate(updated.id(), updated.status(), discordUser);
                        plugin.getBungeeBridge().broadcastStatusUpdate(null, updated.id(), updated.status(), discordUser);
                    });
                });
    }

    private void sendWebhookReport(Report report) {
        String json = buildWebhookJson(report);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(webhookUrl))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

        httpClient.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                .exceptionally(ex -> {
                    plugin.getLogger().warning("Discord webhook error: " + ex.getMessage());
                    return null;
                });
    }

    private String buildWebhookJson(Report report) {
        LanguageManager lang = plugin.getLanguageManager();
        String avatarPart = (webhookAvatarUrl != null && !webhookAvatarUrl.isBlank())
                ? "\"avatar_url\":\"" + escapeJson(webhookAvatarUrl) + "\","
                : "";
        String title = msg("webhook-title").replace("<id>", String.valueOf(report.id()));

        StringBuilder fields = new StringBuilder();
        fields.append("{\"name\":\"").append(escapeJson(msg("field-reporter"))).append("\",\"value\":\"").append(escapeJson(report.reporterName())).append("\",\"inline\":true},");
        fields.append("{\"name\":\"").append(escapeJson(msg("field-reported"))).append("\",\"value\":\"").append(escapeJson(report.reportedName())).append("\",\"inline\":true},");
        fields.append("{\"name\":\"").append(escapeJson(msg("field-server"))).append("\",\"value\":\"").append(escapeJson(report.serverName())).append("\",\"inline\":true},");
        if (plugin.isFeatureEnabled("priorities")) {
            fields.append("{\"name\":\"").append(escapeJson(msg("field-priority"))).append("\",\"value\":\"").append(report.priority().name()).append("\",\"inline\":true},");
        }
        fields.append("{\"name\":\"").append(escapeJson(msg("field-offense"))).append("\",\"value\":\"").append(escapeJson(lang.offenseLabel(discordLang, report.offenseType()))).append("\",\"inline\":true},");
        fields.append("{\"name\":\"").append(escapeJson(msg("field-count-24h"))).append("\",\"value\":\"").append(report.reportedCount24h()).append("\",\"inline\":true},");
        fields.append("{\"name\":\"").append(escapeJson(msg("field-status"))).append("\",\"value\":\"").append(report.status().name()).append("\",\"inline\":true},");
        fields.append("{\"name\":\"").append(escapeJson(msg("field-reason"))).append("\",\"value\":\"").append(escapeJson(report.reason())).append("\",\"inline\":false}");

        return "{"
                + "\"username\":\"" + escapeJson(webhookUsername) + "\","
                + avatarPart
                + "\"embeds\":[{"
                + "\"title\":\"" + escapeJson(title) + "\","
                + "\"color\":" + report.status().getDiscordColor() + ","
                + "\"thumbnail\":{\"url\":\"https://mc-heads.net/avatar/" + escapeJson(report.reportedName()) + "/64\"},"
                + "\"fields\":[" + fields + "],"
                + "\"footer\":{\"text\":\"" + escapeJson(footerText) + "\"},"
                + "\"timestamp\":\"" + Instant.ofEpochMilli(report.createdAt()).toString() + "\""
                + "}]"
                + "}";
    }

    private String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "");
    }
}
