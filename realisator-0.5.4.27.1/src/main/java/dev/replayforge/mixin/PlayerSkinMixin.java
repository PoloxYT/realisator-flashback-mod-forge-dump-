package dev.replayforge.mixin;

import dev.replayforge.client.PlayerSkins;
import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayer.class)
public abstract class PlayerSkinMixin {
    @Inject(method = "getSkinTextureLocation", at = @At("HEAD"), cancellable = true)
    private void realisator$localSkin(CallbackInfoReturnable<ResourceLocation> cir) {
        if (!ReplayManager.isActive()) return;
        ResourceLocation texture = PlayerSkins.get(((AbstractClientPlayer) (Object) this).getUUID());
        if (texture != null) cir.setReturnValue(texture);
    }

    @Inject(method = "getModelName", at = @At("HEAD"), cancellable = true)
    private void realisator$recordedSkinModel(CallbackInfoReturnable<String> cir) {
        if (!ReplayManager.isActive()) return;
        String model = PlayerSkins.getModel(((AbstractClientPlayer) (Object) this).getUUID());
        if (model != null) cir.setReturnValue(model);
    }
}
