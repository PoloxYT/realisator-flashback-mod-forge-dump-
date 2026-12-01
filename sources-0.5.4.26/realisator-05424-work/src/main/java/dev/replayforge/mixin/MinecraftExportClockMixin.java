package dev.replayforge.mixin;

import dev.replayforge.export.Exporter;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The launcher may ask Minecraft to tick several times between two GPU frames
 * when export/FFmpeg is slow. Those ticks must not advance the replay world:
 * only the VIDEO clock is allowed to advance the full client simulation.
 *
 * Exporter manually calls the existing MinecraftAccess.rf$tick() invoker with
 * manualWorldTick=true. All other ticks are suppressed at the outermost entry
 * point, so vanilla and other client subsystems cannot run ahead of the movie.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftExportClockMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void realisator$freezeRealtimeClientTick(CallbackInfo ci) {
        if (Exporter.suppressRealtimeWorldTicks()) {
            Exporter.onRealtimeClientTickDiscarded();
            ci.cancel();
        }
    }
}
