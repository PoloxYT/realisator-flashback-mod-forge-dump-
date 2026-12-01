package dev.replayforge.edit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.replayforge.ReplayForge;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Map;

/**
 * Edits are kept BESIDE, not inside, the .mcpr. Saving is atomic, tied to the
 * absolute replay location and resilient against incomplete/missing sidecars.
 */
public final class TimelineStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Path activeReplay;
    private static Path sidecar;
    private static long lastSaved = -1;
    private static long lastCheck;
    private TimelineStorage() {}

    public static void open(Path replay) {
        activeReplay = replay.toAbsolutePath().normalize();
        lastSaved = -1;
        lastCheck = 0;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(activeReplay.toString().getBytes(StandardCharsets.UTF_8));
            String name = activeReplay.getFileName().toString().replaceAll("[^A-Za-z0-9._-]", "_");
            Path dir = activeReplay.getParent().resolve("realisator_edits");
            sidecar = dir.resolve(name + "." + HexFormat.of().formatHex(digest, 0, 8) + ".json");
            load();
        } catch (Exception ex) {
            sidecar = null;
            ReplayForge.LOGGER.error("Could not find Realisator edits sidecar", ex);
        }
    }

    public static void close() {
        save();
        activeReplay = null;
        sidecar = null;
        lastSaved = -1;
    }

    /** Called on the client tick; at most one filesystem check every 2s. */
    public static void tick() {
        long now = System.currentTimeMillis();
        if (now - lastCheck < 2000) return;
        lastCheck = now;
        if (sidecar != null && lastSaved != Timeline.revision()) save();
    }

    public static void save() {
        if (sidecar == null || lastSaved == Timeline.revision()) return;
        try {
            Files.createDirectories(sidecar.getParent());
            JsonObject root = new JsonObject();
            root.addProperty("version", 1);
            root.addProperty("in", Timeline.inPoint);
            root.addProperty("out", Timeline.outPoint);
            root.addProperty("interpolation", Timeline.current.name());
            Timeline.State state = Timeline.snapshot();
            JsonArray enabled = new JsonArray(), visible = new JsonArray();
            for (boolean b : state.enabled()) enabled.add(b);
            for (boolean b : state.visible()) visible.add(b);
            root.add("enabled", enabled); root.add("visible", visible);
            JsonArray camera = new JsonArray();
            for (Keyframe k : Timeline.keyframes()) {
                JsonObject o = new JsonObject();
                o.addProperty("t", k.time()); o.addProperty("x", k.x()); o.addProperty("y", k.y()); o.addProperty("z", k.z());
                o.addProperty("yaw", k.yaw()); o.addProperty("pitch", k.pitch()); o.addProperty("roll", k.roll());
                o.addProperty("fov", k.fov()); o.addProperty("interp", k.interp().name()); camera.add(o);
            }
            root.add("camera", camera);
            JsonObject tracks = new JsonObject();
            for (ScalarTrack track : ScalarTrack.values()) {
                JsonArray arr = new JsonArray();
                for (ScalarKey k : Timeline.scalars(track)) {
                    JsonObject o = new JsonObject();
                    o.addProperty("t", k.time()); o.addProperty("v", k.value()); o.addProperty("interp", k.interp().name()); arr.add(o);
                }
                tracks.add(track.name(), arr);
            }
            root.add("tracks", tracks);
            JsonArray blocks = new JsonArray();
            for (var frame : state.blocks().frames().entrySet()) {
                JsonObject f = new JsonObject();
                f.addProperty("t", frame.getKey());
                JsonArray changes = new JsonArray();
                for (var change : frame.getValue().entrySet()) {
                    JsonObject c = new JsonObject();
                    c.addProperty("x", change.getKey().getX()); c.addProperty("y", change.getKey().getY());
                    c.addProperty("z", change.getKey().getZ());
                    c.add("block", writeBlock(change.getValue())); changes.add(c);
                }
                f.add("changes", changes); blocks.add(f);
            }
            root.add("blocks", blocks);
            Path tmp = sidecar.resolveSibling(sidecar.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) { GSON.toJson(root, writer); }
            try { Files.move(tmp, sidecar, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(tmp, sidecar, StandardCopyOption.REPLACE_EXISTING);
            }
            lastSaved = Timeline.revision();
        } catch (Exception ex) {
            ReplayForge.LOGGER.error("Could not save replay edits to {}", sidecar, ex);
        }
    }

    private static void load() {
        if (sidecar == null || !Files.isRegularFile(sidecar)) {
            lastSaved = Timeline.revision();
            return;
        }
        try (Reader rd = Files.newBufferedReader(sidecar, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(rd).getAsJsonObject();
            Timeline.clear();
            if (root.has("interpolation")) Timeline.current = readInterp(root.get("interpolation"), Interp.SMOOTH);
            if (root.has("camera")) for (JsonElement el : root.getAsJsonArray("camera")) {
                JsonObject o = el.getAsJsonObject();
                Timeline.add(new Keyframe(o.get("t").getAsLong(), o.get("x").getAsDouble(),
                        o.get("y").getAsDouble(), o.get("z").getAsDouble(),
                        o.get("yaw").getAsFloat(), o.get("pitch").getAsFloat(),
                        o.get("roll").getAsFloat(), o.get("fov").getAsFloat(),
                        readInterp(o.get("interp"), Timeline.current)));
            }
            if (root.has("tracks")) {
                JsonObject tracks = root.getAsJsonObject("tracks");
                for (ScalarTrack track : ScalarTrack.values()) if (tracks.has(track.name())) {
                    for (JsonElement el : tracks.getAsJsonArray(track.name())) {
                        JsonObject o = el.getAsJsonObject();
                        Timeline.addScalar(track, new ScalarKey(o.get("t").getAsLong(),
                                o.get("v").getAsDouble(), readInterp(o.get("interp"), Timeline.current)));
                    }
                }
            }
            if (root.has("blocks")) for (JsonElement el : root.getAsJsonArray("blocks")) {
                JsonObject f = el.getAsJsonObject();
                Map<BlockPos, BlockState> changes = new java.util.LinkedHashMap<>();
                for (JsonElement entry : f.getAsJsonArray("changes")) {
                    JsonObject c = entry.getAsJsonObject();
                    BlockPos pos = new BlockPos(c.get("x").getAsInt(), c.get("y").getAsInt(), c.get("z").getAsInt());
                    changes.put(pos, readBlock(c.getAsJsonObject("block")));
                }
                BlockOverrides.putAt(new BlockOverrides.Frame(f.get("t").getAsLong(), changes), f.get("t").getAsLong());
            }
            if (root.has("in")) Timeline.inPoint = root.get("in").getAsLong();
            if (root.has("out")) Timeline.outPoint = root.get("out").getAsLong();
            Timeline.sanitizeRangeMarkers();
            if (root.has("enabled")) {
                JsonArray arr = root.getAsJsonArray("enabled");
                for (int i = 0; i < Math.min(arr.size(), Timeline.trackCount()); i++) Timeline.setEnabled(i, arr.get(i).getAsBoolean());
            }
            if (root.has("visible")) {
                JsonArray arr = root.getAsJsonArray("visible");
                for (int i = 0; i < Math.min(arr.size(), Timeline.trackCount()); i++) Timeline.setVisible(i, arr.get(i).getAsBoolean());
            }
            lastSaved = Timeline.revision();
            ReplayForge.LOGGER.info("Loaded Realisator keyframes from {}", sidecar);
        } catch (Exception ex) {
            ReplayForge.LOGGER.error("Could not load Realisator edits from {} (file left untouched)", sidecar, ex);
            // Do not keep a partially loaded timeline or overwrite a damaged JSON.
            Timeline.clear();
            sidecar = null;
        }
    }

    private static Interp readInterp(JsonElement value, Interp fallback) {
        if (value == null) return fallback;
        try { return Interp.valueOf(value.getAsString()); } catch (Exception ex) { return fallback; }
    }

    private static JsonObject writeBlock(BlockState state) {
        JsonObject obj = new JsonObject();
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        obj.addProperty("id", key == null ? "minecraft:air" : key.toString());
        JsonObject props = new JsonObject();
        for (var e : state.getValues().entrySet()) props.addProperty(e.getKey().getName(), propValue(e.getKey(), e.getValue()));
        obj.add("properties", props);
        return obj;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static String propValue(Property prop, Comparable value) { return prop.getName(value); }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState applyProperty(BlockState state, Property prop, String value) {
        var parsed = prop.getValue(value);
        return parsed.isPresent() ? state.setValue(prop, (Comparable) parsed.get()) : state;
    }

    private static BlockState readBlock(JsonObject obj) {
        ResourceLocation id = ResourceLocation.tryParse(obj.get("id").getAsString());
        Block block = id == null ? Blocks.AIR : ForgeRegistries.BLOCKS.getValue(id);
        BlockState state = (block == null ? Blocks.AIR : block).defaultBlockState();
        if (obj.has("properties")) {
            JsonObject props = obj.getAsJsonObject("properties");
            for (var entry : props.entrySet()) {
                Property<?> prop = state.getBlock().getStateDefinition().getProperty(entry.getKey());
                if (prop != null) state = applyProperty(state, prop, entry.getValue().getAsString());
            }
        }
        return state;
    }
}
