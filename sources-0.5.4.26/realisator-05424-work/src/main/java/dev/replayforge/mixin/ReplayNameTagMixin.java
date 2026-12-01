package dev.replayforge.mixin;

import dev.replayforge.ReplayForge;
import dev.replayforge.client.Visuals;
import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hard stop for vanilla player nameplates during replay.
 *
 * shouldShowName prevents the normal scheduling path. renderNameTag is a second,
 * lower-level guard so an override or another call site cannot re-enable the
 * actual vanilla nameplate once it reaches EntityRenderer.
 */
@Mixin(EntityRenderer.class)
public abstract class ReplayNameTagMixin {
    private static boolean realisator$loggedSuppression;

    private static boolean realisator$shouldHide(Entity entity) {
        return ReplayManager.isActive() && !Visuals.nametags && entity instanceof Player;
    }

    @Inject(method = "shouldShowName", at = @At("HEAD"), cancellable = true)
    private void realisator$hideReplayPlayerNametags(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (realisator$shouldHide(entity)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "renderNameTag", at = @At("HEAD"), cancellable = true)
    private void realisator$cancelReplayPlayerNameplate(
            Entity entity,
            Component displayName,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            CallbackInfo ci) {
        if (!realisator$shouldHide(entity)) return;

        if (!realisator$loggedSuppression) {
            realisator$loggedSuppression = true;
            ReplayForge.LOGGER.info("[Realisator] Disabled vanilla replay player nameplates (Render Nametags is off).");
        }
        ci.cancel();
    }
}
