package dev.replayforge.format;

import com.google.gson.Gson;
import it.unimi.dsi.fastutil.longs.LongArrayList;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.*;

/**
 * Lecture/écriture du format .mcpr (archive ZIP) :
 *  - metaData.json
 *  - recording.tmcpr : suite de [int32 BE temps ms][int32 BE taille][octets du paquet = VarInt id + charge utile]
 *  - markers.json (optionnel) : liste de { realTimestamp, value: { name, x, y, z, yaw, pitch, roll } }
 */
public final class McprIO {
    private static final Gson GSON = new Gson();

    private static final class MarkerValue {
        String name;
        double x, y, z;
        float yaw, pitch, roll;
    }

    private static final class MarkerEntry {
        long realTimestamp;
        MarkerValue value;
    }

    private McprIO() {}

    public static ReplayMetadata readMetadata(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry e = zip.getEntry("metaData.json");
            if (e == null) throw new IOException("metaData.json missing");
            try (Reader r = new InputStreamReader(zip.getInputStream(e), StandardCharsets.UTF_8)) {
                ReplayMetadata m = GSON.fromJson(r, ReplayMetadata.class);
                if (m == null) throw new IOException("metaData.json empty");
                return m;
            }
        }
    }

    public static ReplaySession read(Path file) throws IOException {
        ReplayMetadata meta = readMetadata(file);
        LongArrayList times = new LongArrayList();
        List<byte[]> data = new ArrayList<>();
        List<Marker> markers = new ArrayList<>();
        List<InventorySnapshot> inventory = new ArrayList<>();
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry e = zip.getEntry("recording.tmcpr");
            if (e == null) throw new IOException("recording.tmcpr missing");
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(zip.getInputStream(e), 1 << 16))) {
                while (true) {
                    try {
                        int ts = in.readInt();
                        int len = in.readInt();
                        if (len < 0 || len > (1 << 28)) throw new IOException("corrupted packet size " + len);
                        byte[] d = new byte[len];
                        in.readFully(d);
                        times.add(ts & 0xFFFFFFFFL);
                        data.add(d);
                    } catch (EOFException eof) {
                        break; // fin du fichier, ou dernier paquet tronqué après un crash
                    }
                }
            }
            // Entrée propriétaire optionnelle : les anciens .mcpr restent compatibles.
            ZipEntry ie = zip.getEntry("realisator/inventory.json");
            if (ie != null) {
                try (Reader r = new InputStreamReader(zip.getInputStream(ie), StandardCharsets.UTF_8)) {
                    InventorySnapshot[] arr = GSON.fromJson(r, InventorySnapshot[].class);
                    if (arr != null) {
                        for (InventorySnapshot snap : arr) if (snap != null && snap.uuid != null) inventory.add(snap);
                    }
                } catch (RuntimeException ignored) {
                    // Un inventory.json corrompu n'invalide pas le film entier.
                }
            }
            ZipEntry me = zip.getEntry("markers.json");
            if (me != null) {
                try (Reader r = new InputStreamReader(zip.getInputStream(me), StandardCharsets.UTF_8)) {
                    MarkerEntry[] arr = GSON.fromJson(r, MarkerEntry[].class);
                    if (arr != null) {
                        for (MarkerEntry m : arr) {
                            if (m == null || m.value == null) continue;
                            markers.add(new Marker(m.realTimestamp, m.value.name == null ? "" : m.value.name,
                                    m.value.x, m.value.y, m.value.z, m.value.yaw, m.value.pitch));
                        }
                    }
                } catch (RuntimeException ignored) {
                    // markers.json illisible : le replay reste utilisable
                }
            }
        }
        markers.sort(java.util.Comparator.comparingLong(Marker::time));
        return new ReplaySession(meta, times.toLongArray(), data.toArray(new byte[0][]), markers, inventory);
    }

    /** Assemble l'archive .mcpr à partir du fichier brut déjà écrit au fil de l'eau. */
    public static void write(Path tmcpr, ReplayMetadata meta, List<Marker> markers, Path out) throws IOException {
        write(tmcpr, meta, markers, List.of(), out);
    }

    public static void write(Path tmcpr, ReplayMetadata meta, List<Marker> markers,
                             List<InventorySnapshot> inventory, Path out) throws IOException {
        Path tmpOut = out.resolveSibling(out.getFileName() + ".part");
        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(tmpOut)))) {
            zos.setLevel(Deflater.BEST_SPEED);
            zos.putNextEntry(new ZipEntry("metaData.json"));
            zos.write(GSON.toJson(meta).getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("recording.tmcpr"));
            Files.copy(tmcpr, zos);
            zos.closeEntry();
            if (inventory != null && !inventory.isEmpty()) {
                zos.putNextEntry(new ZipEntry("realisator/inventory.json"));
                zos.write(GSON.toJson(inventory).getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
            if (markers != null && !markers.isEmpty()) {
                List<MarkerEntry> list = new ArrayList<>();
                for (Marker m : markers) {
                    MarkerEntry me = new MarkerEntry();
                    me.realTimestamp = m.time();
                    me.value = new MarkerValue();
                    me.value.name = m.name();
                    me.value.x = m.x();
                    me.value.y = m.y();
                    me.value.z = m.z();
                    me.value.yaw = m.yaw();
                    me.value.pitch = m.pitch();
                    list.add(me);
                }
                zos.putNextEntry(new ZipEntry("markers.json"));
                zos.write(GSON.toJson(list).getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        Files.move(tmpOut, out, StandardCopyOption.REPLACE_EXISTING);
        Files.deleteIfExists(tmcpr);
    }
}
