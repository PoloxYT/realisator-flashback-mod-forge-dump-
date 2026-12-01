package dev.replayforge.mixin;

import dev.replayforge.export.Exporter;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Offline video export has a controlled 20 TPS clock and already supplies a
 * separate, exact partial tick for the 24-120 FPS output. Vanilla client network
 * smoothing takes three simulation ticks to approach each incoming server
 * movement target. In a replay, new recorded movement packets may arrive every
 * tick; the 3-tick chase introduces visible uneven catch-up at output-frame
 * boundaries, despite a perfectly smooth camera and 60 unique GPU frames.
 *
 * During offline export only, use a ONE-tick target so the normal renderer's
 * (xo -> x, partialTick) interpolation can produce smooth in-between samples.
 * Interactive preview and real multiplayer networking are untouched.
 *
 * Only normal relative movement packets are changed. Teleports deliberately
 * retain vanilla behavior, preventing large teleports from being smeared.
 */
@Mixin(ClientPacketListener.class)
public abstract class ReplayEntityInterpolationMixin {
    @ModifyArg(
        method = "handleMoveEntity",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;lerpTo(DDDFFIZ)V"),
        index = 5,
        require = 0
    )
    private int realisator$oneTickReplayMotion(int vanillaSteps) {
        // Play's vanilla lerp is the baseline: do not shorten it during
        // export unless the user explicitly chooses the experimental path.
        return Exporter.isRunning() && dev.replayforge.export.ExportSettings.current().useRecordedEntityMotion()
                ? 1 : vanillaSteps;
    }
}
