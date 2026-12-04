package dev.eychro.solarReports.skin;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.eychro.solarReports.SolarReports;
import net.skinsrestorer.api.SkinsRestorer;
import net.skinsrestorer.api.SkinsRestorerProvider;
import net.skinsrestorer.api.property.SkinProperty;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Resolves player head textures asynchronously with full non-premium (offline-mode)
 * support via SkinsRestorer v15 API, with automatic caching and safe fallbacks.
 */
public class SkinService {

    private static final long CACHE_TTL_MS = 15L * 60L * 1000L;

    private record CachedSkin(String value, String signature, long expiresAt) {
        boolean isExpired() {
            return System.currentTimeMillis() > expiresAt;
        }
    }

    private final SolarReports plugin;
    private final Map<String, CachedSkin> cache = new ConcurrentHashMap<>();
    private boolean skinsRestorerAvailable = false;

    public SkinService(SolarReports plugin) {
        this.plugin = plugin;
        detectSkinsRestorer();
    }

    private void detectSkinsRestorer() {
        if (Bukkit.getPluginManager().isPluginEnabled("SkinsRestorer")) {
            try {
                SkinsRestorerProvider.get();
                skinsRestorerAvailable = true;
                plugin.getLogger().info("SkinsRestorer detected! Non-premium head skins enabled.");
            } catch (Throwable t) {
                skinsRestorerAvailable = false;
                plugin.getLogger().warning("SkinsRestorer plugin found, but API is unavailable: " + t.getMessage());
            }
        }
    }

    /**
     * Applies cached skin synchronously if available, or creates a basic profile and
     * asynchronously resolves the real skin (SkinsRestorer / Mojang) then invokes onReady on the main thread.
     */
    public ItemStack createPlayerHead(UUID uuid, String playerName, Consumer<ItemStack> onUpdatedAsync) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();

        // 1. Fast path: if player is online on this server, copy their active PlayerProfile (already includes SkinsRestorer textures!)
        Player online = Bukkit.getPlayer(uuid);
        if (online == null && playerName != null) {
            online = Bukkit.getPlayerExact(playerName);
        }
        if (online != null) {
            PlayerProfile onlineProfile = online.getPlayerProfile();
            if (onlineProfile.hasTextures()) {
                meta.setPlayerProfile(onlineProfile);
                head.setItemMeta(meta);
                cacheProfileTextures(playerName, onlineProfile);
                return head;
            }
        }

        // 2. Fast path: check in-memory cache
        String key = cacheKey(uuid, playerName);
        CachedSkin cached = cache.get(key);
        if (cached != null && !cached.isExpired()) {
            applyTexture(meta, uuid, playerName, cached.value(), cached.signature());
            head.setItemMeta(meta);
            return head;
        }

        // 3. Fallback immediate profile (so GUI opens instantly without lag)
        PlayerProfile initial = Bukkit.createProfile(uuid, sanitizeName(playerName));
        meta.setPlayerProfile(initial);
        head.setItemMeta(meta);

        // 4. Async fetch from SkinsRestorer (or Mojang profile completion)
        if (onUpdatedAsync != null) {
            resolveTextureAsync(uuid, playerName).thenAccept(optSkin -> {
                if (optSkin.isEmpty()) return;
                CachedSkin resolved = optSkin.get();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    ItemStack updated = head.clone();
                    if (updated.getItemMeta() instanceof SkullMeta updatedMeta) {
                        applyTexture(updatedMeta, uuid, playerName, resolved.value(), resolved.signature());
                        updated.setItemMeta(updatedMeta);
                        onUpdatedAsync.accept(updated);
                    }
                });
            });
        }

        return head;
    }

    private CompletableFuture<Optional<CachedSkin>> resolveTextureAsync(UUID uuid, String playerName) {
        return CompletableFuture.supplyAsync(() -> {
            String key = cacheKey(uuid, playerName);

            // Try SkinsRestorer v15 first (essential for non-premium / cracked networks!)
            if (skinsRestorerAvailable && plugin.isFeatureEnabled("skinsrestorer")) {
                try {
                    SkinsRestorer api = SkinsRestorerProvider.get();
                    Optional<SkinProperty> prop = api.getPlayerStorage()
                            .getSkinForPlayer(uuid, playerName, Bukkit.getOnlineMode());
                    if (prop.isEmpty()) {
                        prop = api.getPlayerStorage().getSkinOfPlayer(uuid);
                    }
                    if (prop.isEmpty() && playerName != null && !playerName.isBlank()) {
                        prop = api.getSkinStorage().findSkinData(playerName)
                                .map(result -> result.getProperty());
                    }
                    if (prop.isPresent()) {
                        CachedSkin skin = new CachedSkin(
                                prop.get().getValue(),
                                prop.get().getSignature(),
                                System.currentTimeMillis() + CACHE_TTL_MS
                        );
                        cache.put(key, skin);
                        return Optional.of(skin);
                    }
                } catch (Throwable ignored) {
                    // Fall through to Paper profile completion
                }
            }

            // Fallback: Paper's built-in profile completion (for premium accounts)
            try {
                PlayerProfile profile = Bukkit.createProfile(uuid, sanitizeName(playerName));
                if (profile.complete(true)) {
                    for (ProfileProperty property : profile.getProperties()) {
                        if ("textures".equals(property.getName()) && property.getValue() != null) {
                            CachedSkin skin = new CachedSkin(
                                    property.getValue(),
                                    property.getSignature(),
                                    System.currentTimeMillis() + CACHE_TTL_MS
                            );
                            cache.put(key, skin);
                            return Optional.of(skin);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }

            return Optional.empty();
        });
    }

    private void cacheProfileTextures(String playerName, PlayerProfile profile) {
        if (profile.getId() == null) return;
        for (ProfileProperty prop : profile.getProperties()) {
            if ("textures".equals(prop.getName()) && prop.getValue() != null) {
                cache.put(cacheKey(profile.getId(), playerName),
                        new CachedSkin(prop.getValue(), prop.getSignature(), System.currentTimeMillis() + CACHE_TTL_MS));
                break;
            }
        }
    }

    private void applyTexture(SkullMeta meta, UUID uuid, String name, String value, String signature) {
        PlayerProfile profile = Bukkit.createProfile(uuid, sanitizeName(name));
        profile.setProperty(new ProfileProperty("textures", value, signature));
        meta.setPlayerProfile(profile);
    }

    private String sanitizeName(String name) {
        if (name == null || name.isBlank()) return "Steve";
        return name.length() > 16 ? name.substring(0, 16) : name;
    }

    private String cacheKey(UUID uuid, String name) {
        return uuid != null ? uuid.toString() : (name != null ? name.toLowerCase() : "unknown");
    }

    public boolean isSkinsRestorerAvailable() {
        return skinsRestorerAvailable;
    }
}
