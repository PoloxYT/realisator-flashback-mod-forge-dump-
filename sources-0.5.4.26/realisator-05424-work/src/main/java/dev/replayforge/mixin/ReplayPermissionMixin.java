package dev.replayforge.mixin;

import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The synthetic replay connection has no server permission packet. Grant the
 * local F3+F4 switcher permission for the entire replay lifetime, not only after
 * the loading phase, without changing permissions in ordinary worlds.
 */
@Mixin(LocalPlayer.class)
public abstract class ReplayPermissionMixin {
    @Inject(method = "getPermissionLevel()I", at = @At("HEAD"), cancellable = true)
    private void realisator$replayGameModePermission(CallbackInfoReturnable<Integer> cir) {
        if (ReplayManager.isActive()) {
            cir.setReturnValue(2);
        }
    }
}
