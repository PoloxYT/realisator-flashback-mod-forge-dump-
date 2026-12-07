package dev.replayforge.export;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lance ffmpeg comme processus externe et lui envoie les images RGBA brutes sur stdin. */
public final class FfmpegPipe implements AutoCloseable {
    private static final Pattern ENCODER_LINE = Pattern.compile("^\\s[VAS][.\\w]{5}\\s+(\\S+)");
    private static String cachedExe;
    private static Set<String> cachedEncoders = Set.of();

    private final Process process;
    private final WritableByteChannel channel;
    // Keep ffmpeg's pipe I/O off Minecraft's render thread. A small bounded
    // buffer pool prevents allocating a full RGBA image for each video frame.
    private final ArrayBlockingQueue<ByteBuffer> free = new ArrayBlockingQueue<>(4);
    private final ArrayBlockingQueue<ByteBuffer> pending = new ArrayBlockingQueue<>(4);
    private final AtomicReference<IOException> writerError = new AtomicReference<>();
    private final Thread writer;
    private volatile boolean stopping;

    private FfmpegPipe(Process process, int frameBytes) {
        this.process = process;
        this.channel = Channels.newChannel(process.getOutputStream());
        // Fixed-size pool: never allocate 8+ MB direct buffers while waiting
        // on a slow encoder (which otherwise causes GC and export stalls).
        for (int i = 0; i < 4; i++) free.add(ByteBuffer.allocateDirect(frameBytes));
        writer = new Thread(this::drain, "Realisator-FFmpeg-writer");
        writer.setDaemon(true);
        writer.start();
    }

    private void drain() {
        try {
            while (true) {
                ByteBuffer next = pending.poll(100, TimeUnit.MILLISECONDS);
                if (next == null) {
                    if (stopping) break;
                    continue;
                }
                while (next.hasRemaining()) channel.write(next);
                next.clear();
                free.offer(next);
            }
        } catch (Exception ex) {
            writerError.compareAndSet(null, ex instanceof IOException io ? io : new IOException("FFmpeg writer stopped", ex));
        }
    }

    /** Noms des encodeurs disponibles dans cet ffmpeg (ensemble vide si ffmpeg est introuvable). */
    public static synchronized Set<String> encoders(String exe) {
        if (exe.equals(cachedExe)) return cachedEncoders;
        Set<String> found = new HashSet<>();
        try {
            Process p = new ProcessBuilder(exe, "-hide_banner", "-encoders").redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) {
                    Matcher m = ENCODER_LINE.matcher(line);
                    if (m.find()) found.add(m.group(1));
                }
            }
            p.waitFor(10, TimeUnit.SECONDS);
        } catch (IOException | InterruptedException ignored) {
        }
        cachedExe = exe;
        cachedEncoders = found;
        return found;
    }

    /** rw/rh = taille de rendu (avec supersampling) ; la sortie est ramenée à s.width x s.height. */
    public static FfmpegPipe open(String exe, ExportSettings s, int rw, int rh, Path out) throws IOException {
        List<String> cmd = new ArrayList<>(List.of(exe, "-y", "-loglevel", "error",
                "-f", "rawvideo", "-pix_fmt", "rgba", "-s", rw + "x" + rh, "-r", String.valueOf(s.fps), "-i", "-"));
        StringBuilder vf = new StringBuilder("vflip"); // OpenGL lit l'image à l'envers
        // Flashback also explicitly selects BT.709 for RGB -> YUV conversion.
        // This pass only changes the captured pixels sent to FFmpeg: the
        // framebuffer, Minecraft ticks, entity animation and camera stay untouched.
        if (s.format == ExportFormat.MP4_H264 && s.encodingDetail >= 1) {
            vf.append(",scale=").append(s.width).append(':').append(s.height)
                    .append(":flags=lanczos+accurate_rnd+full_chroma_int:out_color_matrix=bt709")
                    .append(",format=").append(s.encodingDetail >= 2 ? "yuv444p" : "yuv420p");
        } else if (rw != s.width || rh != s.height) {
            vf.append(",scale=").append(s.width).append(':').append(s.height).append(":flags=lanczos");
        }
        if (s.format == ExportFormat.GIF) vf.append(",split[s0][s1];[s0]palettegen[p];[s1][p]paletteuse");
        cmd.add("-vf");
        cmd.add(vf.toString());
        cmd.add("-an");
        cmd.addAll(s.format.codecArgs(s));
        cmd.add(out.toString());
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        long bytes = (long) rw * rh * 4;
        if (bytes > Integer.MAX_VALUE) throw new IOException("Export resolution too large");
        return new FfmpegPipe(pb.start(), (int) bytes);
    }

    public void write(ByteBuffer frame) throws IOException {
        checkWriter();
        int bytes = frame.remaining();
        try {
            // Wait for one of four reusable frames instead of allocating a new
            // direct buffer every time the encoder falls behind.
            ByteBuffer slot = null;
            while (slot == null) {
                checkWriter();
                slot = free.poll(100, TimeUnit.MILLISECONDS);
            }
            if (slot.capacity() != bytes) throw new IOException("Unexpected frame byte count: " + bytes);
            slot.clear();
            slot.put(frame.duplicate());
            slot.flip();
            // Backpressure is deliberate: never drop or reorder export frames.
            while (!pending.offer(slot, 100, TimeUnit.MILLISECONDS)) checkWriter();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while sending video frame", ex);
        }
    }

    private void checkWriter() throws IOException {
        IOException ex = writerError.get();
        if (ex != null) throw ex;
        if (!process.isAlive()) throw new IOException("FFmpeg terminated during export (exit=" + process.exitValue() + ")");
    }

    @Override
    public void close() throws IOException {
        stopping = true;
        try {
            writer.join(120_000);
            if (writer.isAlive()) throw new IOException("FFmpeg writer timeout");
            IOException failure = writerError.get();
            channel.close();
            if (!process.waitFor(120, TimeUnit.SECONDS)) throw new IOException("FFmpeg process timeout");
            if (failure != null) throw failure;
            if (process.exitValue() != 0) throw new IOException("FFmpeg returned exit code " + process.exitValue());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("FFmpeg close interrupted", ex);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    public void abort() {
        stopping = true;
        process.destroyForcibly();
        writer.interrupt();
    }
}
