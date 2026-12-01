package dev.replayforge.mixin;

import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The replay's camera player is synthetic, so PlayerInfo still says SPECTATOR
 * even if MultiPlayerGameMode.setLocalMode() says CREATIVE. Minecraft uses
 * AbstractClientPlayer.isSpectator() for hand / hotbar / normal interactions.
 */
@Mixin(AbstractClientPlayer.class)
public abstract class LocalPlayerModeMixin {
    @Inject(method = "isSpectator()Z", at = @At("HEAD"), cancellable = true)
    private void realisator$isSpectator(CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (ReplayManager.isReady() && mc.player == (Object) this && mc.gameMode != null) {
            cir.setReturnValue(mc.gameMode.getPlayerMode() == GameType.SPECTATOR);
        }
    }

    @Inject(method = "isCreative()Z", at = @At("HEAD"), cancellable = true)
    private void realisator$isCreative(CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (ReplayManager.isReady() && mc.player == (Object) this && mc.gameMode != null) {
            cir.setReturnValue(mc.gameMode.getPlayerMode() == GameType.CREATIVE);
        }
    }
}
