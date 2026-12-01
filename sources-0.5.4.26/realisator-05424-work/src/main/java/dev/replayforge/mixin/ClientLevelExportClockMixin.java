package dev.replayforge.mixin;

import dev.replayforge.export.Exporter;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/** Offline exports tick the replay world from their frame timestamps (50ms/tick),
 * not from Minecraft's realtime 20 TPS clock. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelExportClockMixin {
    @Inject(method = "tickEntities", at = @At("HEAD"), cancellable = true)
    private void realisator$freezeRealtimeEntities(CallbackInfo ci) {
        if (Exporter.suppressRealtimeWorldTicks()) ci.cancel();
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void realisator$freezeRealtimeWorld(BooleanSupplier remaining, CallbackInfo ci) {
        if (Exporter.suppressRealtimeWorldTicks()) ci.cancel();
    }
}
