package dev.replayforge.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.NativeImage;
import dev.replayforge.ReplayForge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/** Manual and recording-time player skins. Recorded textures bypass Minecraft's UUID skin cache. */
public final class PlayerSkins {
    private record RecordedSkin(String url, String model) {}

    private static final Map<UUID, ResourceLocation> MANUAL = new ConcurrentHashMap<>();
    private static final Map<UUID, ResourceLocation> RECORDED = new ConcurrentHashMap<>();
    private static final Map<UUID, String> RECORDED_MODELS = new ConcurrentHashMap<>();
    private static final Set<UUID> RECORDED_PENDING = ConcurrentHashMap.newKeySet();
    private static final AtomicLong GENERATION = new AtomicLong();
    private static final AtomicLong TEXTURE_IDS = new AtomicLong();
    private static volatile UUID pendingPickerUuid;
    private static volatile Screen pendingPickerParent;
    private static final ExecutorService SKIN_IO = Executors.newFixedThreadPool(2, task -> {
        Thread t = new Thread(task, "Realisator-Skin-Download");
        t.setDaemon(true);
        return t;
    });

    private PlayerSkins() {}

    /** Manual skin takes precedence over the texture saved in the replay. */
    public static ResourceLocation get(UUID id) {
        ResourceLocation manual = MANUAL.get(id);
        return manual != null ? manual : RECORDED.get(id);
    }

    public static String getModel(UUID id) { return RECORDED_MODELS.get(id); }

    public static void reset() {
        GENERATION.incrementAndGet();
        RECORDED_PENDING.clear();
        pendingPickerUuid = null;
        pendingPickerParent = null;
        Minecraft mc = Minecraft.getInstance();
        for (ResourceLocation location : MANUAL.values()) mc.getTextureManager().release(location);
        for (ResourceLocation location : RECORDED.values()) mc.getTextureManager().release(location);
        MANUAL.clear();
        RECORDED.clear();
        RECORDED_MODELS.clear();
    }

    /** Opens an in-game browser. It does not depend on AWT, Swing or an external OS window. */
    public static void chooseFile(UUID uuid) {
        Minecraft mc = Minecraft.getInstance();
        Screen parent = mc.screen;
        pendingPickerParent = parent == null ? new TitleScreen() : parent;
        pendingPickerUuid = uuid;
    }

    /** Opens the picker on the next client tick, not in the middle of EditorScreen.render(). */
    public static void tickPicker(Minecraft mc) {
        UUID uuid = pendingPickerUuid;
        if (uuid == null) return;
        Screen parent = pendingPickerParent;
        pendingPickerUuid = null;
        pendingPickerParent = null;
        if (mc.screen == parent) mc.setScreen(new SkinPickerScreen(parent, uuid));
    }

    /** Loads a user-selected 64x64 PNG on the Minecraft client thread. Returns null on success. */
    public static String loadLocal(UUID uuid, Path file) {
        Minecraft mc = Minecraft.getInstance();
        NativeImage image = null;
        try (InputStream in = Files.newInputStream(file)) {
            image = NativeImage.read(in);
            if (image.getWidth() != 64 || image.getHeight() != 64) {
                image.close();
                return "The PNG must be exactly 64x64 pixels.";
            }
            ResourceLocation texture = mc.getTextureManager().register(
                    "realisator_manual_skin_" + uuid.toString().replace("-", "") + "_" + TEXTURE_IDS.incrementAndGet(),
                    new DynamicTexture(image));
            image = null; // DynamicTexture now owns the image.
            ResourceLocation old = MANUAL.put(uuid, texture);
            if (old != null) mc.getTextureManager().release(old);
            ReplayForge.LOGGER.info("Loaded manual skin for replay player {} from {}", uuid, file);
            return null;
        } catch (Exception e) {
            if (image != null) image.close();
            ReplayForge.LOGGER.error("Could not load skin PNG: " + file, e);
            return "Could not load this PNG: " + e.getMessage();
        }
    }

    /**
     * Extracts the historical skin from a recorded GameProfile. The PNG is fetched directly
     * from the immutable Minecraft texture URL, avoiding SkinManager's cache keyed only by UUID.
     */
    public static void captureRecordedProfile(GameProfile profile) {
        if (profile == null || profile.getId() == null) return;
        UUID uuid = profile.getId();
        if (RECORDED_PENDING.contains(uuid) || RECORDED.containsKey(uuid)) return;

        for (var property : profile.getProperties().get("textures")) {
            RecordedSkin skin = parseRecordedSkin(property.getValue());
            if (skin == null) continue;
            if (!RECORDED_PENDING.add(uuid)) return;
            RECORDED_MODELS.put(uuid, skin.model());
            long generation = GENERATION.get();
            SKIN_IO.execute(() -> downloadRecorded(uuid, skin, generation));
            return;
        }
    }

    private static RecordedSkin parseRecordedSkin(String encoded) {
        try {
            String json = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonObject textures = root.getAsJsonObject("textures");
            if (textures == null || !textures.has("SKIN")) return null;
            JsonObject skin = textures.getAsJsonObject("SKIN");
            if (skin == null || !skin.has("url")) return null;
            URI uri = URI.create(skin.get("url").getAsString());
            if (!"textures.minecraft.net".equalsIgnoreCase(uri.getHost())
                    || uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
                ReplayForge.LOGGER.warn("Ignoring untrusted recorded skin URL: {}", uri);
                return null;
            }
            String path = uri.getRawPath();
            if (path == null || !path.startsWith("/texture/")) return null;
            String model = "default";
            if (skin.has("metadata") && skin.getAsJsonObject("metadata").has("model")) {
                model = "slim".equalsIgnoreCase(skin.getAsJsonObject("metadata").get("model").getAsString())
                        ? "slim" : "default";
            }
            return new RecordedSkin("https://textures.minecraft.net" + path, model);
        } catch (Exception e) {
            ReplayForge.LOGGER.debug("Could not parse a recorded skin property", e);
            return null;
        }
    }

    private static void downloadRecorded(UUID uuid, RecordedSkin skin, long generation) {
        NativeImage image = null;
        try {
            URLConnection connection = URI.create(skin.url()).toURL().openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setRequestProperty("User-Agent", "Realisator/0.5.4.26");
            try (InputStream in = connection.getInputStream()) {
                image = NativeImage.read(in);
            }
            if (image.getWidth() != 64 || image.getHeight() != 64) {
                image.close();
                throw new IOException("Recorded skin texture is not 64x64");
            }
            NativeImage ready = image;
            image = null;
            Minecraft.getInstance().execute(() -> {
                if (GENERATION.get() != generation) {
                    ready.close();
                    return;
                }
                try {
                    Minecraft mc = Minecraft.getInstance();
                    ResourceLocation texture = mc.getTextureManager().register(
                            "realisator_recorded_skin_" + uuid.toString().replace("-", "") + "_" + TEXTURE_IDS.incrementAndGet(),
                            new DynamicTexture(ready));
                    ResourceLocation old = RECORDED.put(uuid, texture);
                    if (old != null) mc.getTextureManager().release(old);
                    ReplayForge.LOGGER.info("Restored recording-time skin for {} ({})", uuid, skin.model());
                } catch (Throwable t) {
                    ready.close();
                    ReplayForge.LOGGER.warn("Could not register recorded skin for {}", uuid, t);
                    RECORDED_PENDING.remove(uuid);
                }
            });
        } catch (Exception e) {
            if (image != null) image.close();
            RECORDED_PENDING.remove(uuid);
            ReplayForge.LOGGER.warn("Could not download the skin saved in the replay for {} from {}", uuid, skin.url(), e);
        }
    }
}
