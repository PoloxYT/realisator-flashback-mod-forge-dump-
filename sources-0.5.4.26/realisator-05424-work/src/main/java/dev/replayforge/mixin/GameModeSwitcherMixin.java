package dev.replayforge.mixin;

import dev.replayforge.ReplayForge;
import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.debug.GameModeSwitcherScreen;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepte le point vanilla qui envoie normalement la commande /gamemode.
 * Le replay utilise une connexion cliente synthétique : aucune commande ne doit
 * partir vers ce faux serveur. On récupère directement l'icône choisie dans
 * l'argument de la méthode statique, sans réflexion sur les champs de l'écran.
 */
@Mixin(GameModeSwitcherScreen.class)
public abstract class GameModeSwitcherMixin {
    @Inject(
            method = "switchToHoveredGameMode(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/screens/debug/GameModeSwitcherScreen$GameModeIcon;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void realisator$localReplayMode(
            Minecraft mc, @Coerce Object selectedIcon, CallbackInfo ci) {
        if (!ReplayManager.isActive()) return;

        // Toujours bloquer l'envoi de /gamemode dans un replay, même pendant
        // une transition de chargement où le monde n'est pas encore prêt.
        ci.cancel();
        if (!ReplayManager.isReady()) {
            ReplayForge.LOGGER.warn("Ignored F3+F4 game mode change before replay became ready");
            return;
        }
        if (!(selectedIcon instanceof Enum<?> selected)) {
            ReplayForge.LOGGER.warn("F3+F4 selected icon was unavailable; vanilla command was safely cancelled");
            return;
        }

        try {
            ReplayManager.switchLocalMode(mc, GameType.valueOf(selected.name()));
        } catch (RuntimeException e) {
            ReplayForge.LOGGER.error("Could not apply local F3+F4 game mode in replay", e);
        }
    }
}
