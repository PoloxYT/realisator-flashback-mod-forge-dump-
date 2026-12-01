package dev.replayforge.mixin;

import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The replay world is driven by a synthetic client connection, so its LocalPlayer
 * normally has no operator permission level. Vanilla therefore refuses to open
 * the F3+F4 game-mode switcher. Grant only the minimum level required while a
 * replay is fully ready; normal worlds and multiplayer permissions are unchanged.
 */
@Mixin(LocalPlayer.class)
public abstract class ReplayPermissionMixin {
    @Inject(method = "getPermissionLevel()I", at = @At("HEAD"), cancellable = true)
    private void realisator$replayGameModePermission(CallbackInfoReturnable<Integer> cir) {
        if (ReplayManager.isReady()) {
            // Level 2 is sufficient for the vanilla game-mode switcher.
            cir.setReturnValue(2);
        }
    }
}
