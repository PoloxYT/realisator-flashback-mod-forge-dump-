package dev.replayforge.mixin;

import dev.replayforge.export.Exporter;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Block entities also normally advance on wall-clock client ticks. */
@Mixin(Level.class)
public abstract class LevelExportClockMixin {
    @Inject(method = "tickBlockEntities", at = @At("HEAD"), cancellable = true)
    private void realisator$freezeRealtimeBlockEntities(CallbackInfo ci) {
        if (((Level) (Object) this).isClientSide && Exporter.suppressRealtimeWorldTicks()) ci.cancel();
    }
}
