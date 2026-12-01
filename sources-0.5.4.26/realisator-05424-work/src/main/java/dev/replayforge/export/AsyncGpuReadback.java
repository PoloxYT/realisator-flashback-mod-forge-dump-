package dev.replayforge.export;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * Asynchronous, ordered GPU readback of the export framebuffer.
 *
 * OpenGL glReadPixels(ByteBuffer) is a synchronization point: it waits for the
 * draw calls to finish on the render thread. Read into pixel pack buffers,
 * and collect those buffers two frames later instead. No frames are dropped,
 * and all OpenGL calls remain on Minecraft's render thread.
 */
public final class AsyncGpuReadback implements AutoCloseable {
    @FunctionalInterface
    public interface FrameConsumer {
        void accept(ByteBuffer data, Object metadata) throws IOException;
    }

    private static final int CAPACITY = 3;
    private final int[] pbos = new int[CAPACITY];
    private final ByteBuffer[] buffers = new ByteBuffer[CAPACITY];
    private final long[] fences = new long[CAPACITY];
    private final ArrayDeque<Pending> pending = new ArrayDeque<>();
    private final int bytes;
    private int index;
    private boolean closed;

    private record Pending(int slot, Object metadata) {}

    public AsyncGpuReadback(int width, int height) {
        long total = (long) width * height * 4;
        if (width <= 0 || height <= 0 || total > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Invalid capture size");
        bytes = (int) total;
        int oldPack = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            for (int i = 0; i < CAPACITY; i++) {
                pbos[i] = GL15.glGenBuffers();
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbos[i]);
                GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, (long) bytes, GL15.GL_STREAM_READ);
                buffers[i] = BufferUtils.createByteBuffer(bytes);
            }
        } catch (RuntimeException e) {
            close();
            throw e;
        } finally {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, oldPack);
        }
    }

    /** The requested framebuffer must already be bound for reading. */
    public void submit(int width, int height, Object metadata, FrameConsumer consumer) throws IOException {
        if (closed) throw new IOException("GPU readback is closed");
        // Drain the oldest completed transfer before reusing its PBO slot.
        if (pending.size() == CAPACITY) drainOne(consumer);
        int slot = index;
        index = (index + 1) % CAPACITY;
        int oldPack = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbos[slot]);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
            GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
            fences[slot] = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            pending.addLast(new Pending(slot, metadata));
        } finally {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, oldPack);
        }
    }

    /** Send all already-requested frames to FFmpeg in their original order. */
    public void flush(FrameConsumer consumer) throws IOException {
        while (!pending.isEmpty()) drainOne(consumer);
    }

    private void drainOne(FrameConsumer consumer) throws IOException {
        Pending next = pending.peekFirst();
        if (next == null) return;
        int slot = next.slot();
        long sync = fences[slot];
        if (sync != 0) {
            int status;
            do {
                status = GL32.glClientWaitSync(sync, GL32.GL_SYNC_FLUSH_COMMANDS_BIT, 1_000_000_000L);
                if (status == GL32.GL_WAIT_FAILED) throw new IOException("GPU readback fence failed");
            } while (status == GL32.GL_TIMEOUT_EXPIRED);
            GL32.glDeleteSync(sync);
            fences[slot] = 0;
        }
        int oldPack = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbos[slot]);
            ByteBuffer dst = buffers[slot];
            dst.clear();
            GL15.glGetBufferSubData(GL21.GL_PIXEL_PACK_BUFFER, 0L, dst);
            dst.rewind();
            consumer.accept(dst, next.metadata());
        } finally {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, oldPack);
        }
        pending.removeFirst();
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (int i = 0; i < CAPACITY; i++) {
            if (fences[i] != 0L) GL32.glDeleteSync(fences[i]);
            if (pbos[i] != 0) GL15.glDeleteBuffers(pbos[i]);
            fences[i] = 0;
            pbos[i] = 0;
        }
        pending.clear();
    }
}
