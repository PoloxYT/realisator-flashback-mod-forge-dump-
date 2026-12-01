package dev.replayforge.record;

import com.google.gson.Gson;
import dev.replayforge.ReplayForge;
import dev.replayforge.format.McprIO;
import dev.replayforge.format.ReplayMetadata;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/** Au lancement du jeu, transforme les enregistrements interrompus (.tmp) en .mcpr « recovered_… ». */
public final class Recovery {
    private static boolean done;

    private Recovery() {}

    public static void runOnce(Minecraft mc) {
        if (done) return;
        done = true;
        Path root = RecordingManager.recordingsDir(mc);
        Path tmpDir = root.resolve(".tmp");
        List<Path> orphans;
        try {
            if (!Files.isDirectory(tmpDir)) return;
            try (Stream<Path> s = Files.list(tmpDir)) {
                orphans = s.filter(p -> p.getFileName().toString().endsWith(".tmcpr")).toList();
            }
        } catch (IOException e) {
            return;
        }
        if (orphans.isEmpty()) return;
        CompletableFuture.runAsync(() -> {
            for (Path f : orphans) {
                try {
                    String name = recover(f, root);
                    if (name != null) {
                        mc.execute(() -> mc.gui.getChat().addMessage(Component.translatable("gui.realisator.recovered", name)));
                    }
                } catch (Exception e) {
                    ReplayForge.LOGGER.error("Recovery failed for {}", f, e);
                }
            }
        });
    }

    private static String recover(Path tmcpr, Path root) throws IOException {
        long valid = 0, lastTs = 0;
        int count = 0;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(tmcpr), 1 << 16))) {
            while (true) {
                try {
                    int ts = in.readInt();
                    int len = in.readInt();
                    if (len < 0) break;
                    in.skipNBytes(len);
                    valid += 8L + len;
                    lastTs = ts & 0xFFFFFFFFL;
                    count++;
                } catch (EOFException eof) {
                    break;
                }
            }
        }
        String id = tmcpr.getFileName().toString().replace(".tmcpr", "");
        Path sidecar = tmcpr.resolveSibling(id + ".meta.json");
        if (count == 0) {
            Files.deleteIfExists(tmcpr);
            Files.deleteIfExists(sidecar);
            return null;
        }
        try (FileChannel ch = FileChannel.open(tmcpr, StandardOpenOption.WRITE)) {
            ch.truncate(valid);
        }
        ReplayMetadata meta = new ReplayMetadata();
        if (Files.exists(sidecar)) {
            ReplayMetadata m = new Gson().fromJson(Files.readString(sidecar, StandardCharsets.UTF_8), ReplayMetadata.class);
            if (m != null) meta = m;
        }
        meta.duration = lastTs;
        long date = meta.date > 0 ? meta.date : System.currentTimeMillis();
        meta.date = date;
        Files.createDirectories(root);
        String name = "recovered_" + new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date(date)) + ".mcpr";
        McprIO.write(tmcpr, meta, List.of(), root.resolve(name));
        Files.deleteIfExists(sidecar);
        return name;
    }
}
