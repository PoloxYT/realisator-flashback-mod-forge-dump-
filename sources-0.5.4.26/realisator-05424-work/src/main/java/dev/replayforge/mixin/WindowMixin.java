package dev.replayforge.mixin;

import com.mojang.blaze3d.platform.Window;
import dev.replayforge.export.ExportOverride;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Simule une fenêtre de la taille de l'export pour que le rendu garde le bon rapport d'aspect. */
@Mixin(Window.class)
public abstract class WindowMixin {
    @Inject(method = "getWidth", at = @At("HEAD"), cancellable = true)
    private void replayforge$width(CallbackInfoReturnable<Integer> cir) {
        if (ExportOverride.width > 0) cir.setReturnValue(ExportOverride.width);
    }

    @Inject(method = "getHeight", at = @At("HEAD"), cancellable = true)
    private void replayforge$height(CallbackInfoReturnable<Integer> cir) {
        if (ExportOverride.height > 0) cir.setReturnValue(ExportOverride.height);
    }
}
