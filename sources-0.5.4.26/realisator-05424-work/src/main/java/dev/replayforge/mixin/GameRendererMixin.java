package dev.replayforge.mixin;

import dev.replayforge.client.ViewportRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.replayforge.export.Exporter;

/** Supprime le rendu plein écran du monde quand l'éditeur l'a déjà rendu dans sa propre vue. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    /** Camera/FOV/hand animations follow the video tick, not the host tick. */
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void realisator$freezeRealtimeRendererTick(CallbackInfo ci) {
        if (Exporter.suppressRealtimeWorldTicks()) ci.cancel();
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true)
    private boolean replayforge$skipLevel(boolean renderLevel) {
        return renderLevel && !ViewportRenderer.skipVanillaLevel();
    }

}
