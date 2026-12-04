package dev.eychro.solarReports.i18n;

import dev.eychro.solarReports.SolarReports;
import dev.eychro.solarReports.model.OffenseType;
import dev.eychro.solarReports.model.ReportPriority;
import dev.eychro.solarReports.model.ReportStatus;
import dev.eychro.solarReports.model.SortMode;
import dev.eychro.solarReports.model.StaffPreferences;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LanguageManager {

    public static final List<String> SUPPORTED_LANGUAGES = List.of("es", "en", "pt", "fr");
    private static final Pattern HEX_LEGACY = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final Pattern CODE_LEGACY = Pattern.compile("&([0-9a-fk-orA-FK-OR])");

    private final SolarReports plugin;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final Map<String, YamlConfiguration> bundles = new HashMap<>();
    private String defaultLang = "es";
    private boolean autoDetectClient = true;

    public LanguageManager(SolarReports plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        bundles.clear();
        defaultLang = plugin.getConfig().getString("language.default", "es").toLowerCase(Locale.ROOT);
        if (!SUPPORTED_LANGUAGES.contains(defaultLang)) {
            defaultLang = "en";
        }
        autoDetectClient = plugin.getConfig().getBoolean("language.auto-detect-client", true);

        File dir = new File(plugin.getDataFolder(), "messages");
        if (!dir.exists()) {
            dir.mkdirs();
        }

        for (String lang : SUPPORTED_LANGUAGES) {
            File file = new File(dir, lang + ".yml");
            if (!file.exists()) {
                plugin.saveResource("messages/" + lang + ".yml", false);
            }
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
            try (InputStream defStream = plugin.getResource("messages/" + lang + ".yml")) {
                if (defStream != null) {
                    YamlConfiguration defCfg = YamlConfiguration.loadConfiguration(
                            new InputStreamReader(defStream, StandardCharsets.UTF_8));
                    cfg.setDefaults(defCfg);
                }
            } catch (Exception ignored) {
            }
            bundles.put(lang, cfg);
        }
    }

    public String getDefaultLang() {
        return defaultLang;
    }

    public String resolveLanguage(CommandSender sender) {
        if (sender instanceof Player player) {
            if (plugin.isFeatureEnabled("language-selector")) {
                StaffPreferences prefs = plugin.getCachedPreferences(player.getUniqueId());
                if (prefs != null && prefs.getLanguage() != null && SUPPORTED_LANGUAGES.contains(prefs.getLanguage())) {
                    return prefs.getLanguage();
                }
            }
            if (autoDetectClient) {
                String clientLang = player.locale().getLanguage().toLowerCase(Locale.ROOT);
                if (SUPPORTED_LANGUAGES.contains(clientLang)) {
                    return clientLang;
                }
            }
        }
        return defaultLang;
    }

    public String raw(String lang, String path) {
        YamlConfiguration cfg = bundles.getOrDefault(lang, bundles.get(defaultLang));
        if (cfg == null) return path;
        if (cfg.isString(path)) {
            return cfg.getString(path, "");
        }
        YamlConfiguration fallback = bundles.get("en");
        return fallback != null ? fallback.getString(path, path) : path;
    }

    public List<String> rawList(String lang, String path) {
        YamlConfiguration cfg = bundles.getOrDefault(lang, bundles.get(defaultLang));
        if (cfg != null && cfg.isList(path)) {
            return cfg.getStringList(path);
        }
        YamlConfiguration fallback = bundles.get("en");
        if (fallback != null && fallback.isList(path)) {
            return fallback.getStringList(path);
        }
        return Collections.emptyList();
    }

    /**
     * Converts legacy '&' color/format codes (including '&#RRGGBB') into MiniMessage tags
     * while preserving existing MiniMessage tags and placeholders.
     */
    public String toMiniMessage(String input) {
        if (input == null || input.isEmpty()) return "";
        String result = input;
        if (result.indexOf('&') != -1) {
            Matcher hex = HEX_LEGACY.matcher(result);
            StringBuilder sb = new StringBuilder();
            while (hex.find()) {
                hex.appendReplacement(sb, "<#" + hex.group(1) + ">");
            }
            hex.appendTail(sb);
            result = sb.toString();

            Matcher code = CODE_LEGACY.matcher(result);
            sb = new StringBuilder();
            while (code.find()) {
                String replacement = switch (Character.toLowerCase(code.group(1).charAt(0))) {
                    case '0' -> "<black>";
                    case '1' -> "<dark_blue>";
                    case '2' -> "<dark_green>";
                    case '3' -> "<dark_aqua>";
                    case '4' -> "<dark_red>";
                    case '5' -> "<dark_purple>";
                    case '6' -> "<gold>";
                    case '7' -> "<gray>";
                    case '8' -> "<dark_gray>";
                    case '9' -> "<blue>";
                    case 'a' -> "<green>";
                    case 'b' -> "<aqua>";
                    case 'c' -> "<red>";
                    case 'd' -> "<light_purple>";
                    case 'e' -> "<yellow>";
                    case 'f' -> "<white>";
                    case 'k' -> "<obfuscated>";
                    case 'l' -> "<bold>";
                    case 'm' -> "<strikethrough>";
                    case 'n' -> "<underlined>";
                    case 'o' -> "<italic>";
                    case 'r' -> "<reset>";
                    default -> code.group(0);
                };
                code.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            }
            code.appendTail(sb);
            result = sb.toString();
        }
        return result;
    }

    public Component component(CommandSender sender, String path, TagResolver... resolvers) {
        String lang = resolveLanguage(sender);
        return componentByLang(lang, path, resolvers);
    }

    public Component componentByLang(String lang, String path, TagResolver... resolvers) {
        String template = toMiniMessage(raw(lang, path));
        if (template.isEmpty()) {
            return Component.empty();
        }
        String prefixRaw = toMiniMessage(raw(lang, "prefix"));
        TagResolver all = TagResolver.builder()
                .resolver(Placeholder.parsed("prefix", prefixRaw))
                .resolvers(resolvers)
                .build();
        return miniMessage.deserialize(template, all);
    }

    public Component guiText(CommandSender sender, String path, TagResolver... resolvers) {
        return component(sender, path, resolvers).decoration(TextDecoration.ITALIC, false);
    }

    public Component guiParsed(String text, TagResolver... resolvers) {
        return miniMessage.deserialize(toMiniMessage(text), resolvers).decoration(TextDecoration.ITALIC, false);
    }

    public List<Component> guiLore(CommandSender sender, String path, TagResolver... resolvers) {
        String lang = resolveLanguage(sender);
        List<String> lines = rawList(lang, path);
        List<Component> result = new ArrayList<>(lines.size());
        for (String line : lines) {
            result.add(miniMessage.deserialize(toMiniMessage(line), resolvers).decoration(TextDecoration.ITALIC, false));
        }
        return result;
    }

    /**
     * Sends a localized message unless its template is blank (allowing admins to silence any message).
     */
    public void send(CommandSender sender, String path, TagResolver... resolvers) {
        String lang = resolveLanguage(sender);
        String rawTemplate = raw(lang, path);
        if (rawTemplate == null || rawTemplate.isBlank()) {
            return;
        }
        sender.sendMessage(componentByLang(lang, path, resolvers));
    }

    public String statusRaw(String lang, ReportStatus status) {
        return toMiniMessage(raw(lang, "status." + status.name()));
    }

    public String priorityRaw(String lang, ReportPriority priority) {
        return toMiniMessage(raw(lang, "priority." + priority.name()));
    }

    public String priorityBadgeRaw(String lang, ReportPriority priority) {
        if (priority == ReportPriority.NORMAL) {
            return "";
        }
        return "<dark_gray>[</dark_gray>" + priorityRaw(lang, priority) + "<dark_gray>]</dark_gray>";
    }

    public String sortLabel(String lang, SortMode mode) {
        return raw(lang, "sort." + mode.name());
    }

    public String offenseLabel(String lang, OffenseType offense) {
        if (offense == null) {
            return raw(lang, "offense.ALL");
        }
        return raw(lang, "offense." + offense.name());
    }

    public String nextLanguage(String current) {
        int idx = SUPPORTED_LANGUAGES.indexOf(current);
        return SUPPORTED_LANGUAGES.get((idx + 1) % SUPPORTED_LANGUAGES.size());
    }

    public MiniMessage miniMessage() {
        return miniMessage;
    }
}
