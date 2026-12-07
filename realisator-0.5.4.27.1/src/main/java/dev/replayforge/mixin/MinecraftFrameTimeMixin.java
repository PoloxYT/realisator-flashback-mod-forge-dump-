package dev.replayforge.mixin;

import dev.replayforge.export.Exporter;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Mods rendering custom actors often consult Minecraft.getFrameTime() or
 * getDeltaFrameTime(), ignoring the partial tick passed to renderLevel().
 * During offline rendering these must refer to video time, not to the slow
 * wall-clock time spent reading pixels and encoding video frames.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftFrameTimeMixin {
    @Inject(method = "getFrameTime", at = @At("HEAD"), cancellable = true)
    private void realisator$videoPartialTick(CallbackInfoReturnable<Float> cir) {
        if (Exporter.isRunning()) cir.setReturnValue(Exporter.clockPartialTick());
    }

    @Inject(method = "getDeltaFrameTime", at = @At("HEAD"), cancellable = true)
    private void realisator$videoDelta(CallbackInfoReturnable<Float> cir) {
        if (Exporter.isRunning()) cir.setReturnValue(Exporter.clockDeltaTicks());
    }
}
