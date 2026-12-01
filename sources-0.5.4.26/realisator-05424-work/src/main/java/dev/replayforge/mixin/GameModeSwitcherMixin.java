package dev.replayforge.mixin;

import dev.replayforge.playback.ReplayManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.debug.GameModeSwitcherScreen;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Détourne uniquement l'action du sélecteur F3+F4 pendant un replay hors ligne.
 * Le sélecteur Minecraft et ses raccourcis restent strictement ceux de vanilla. */
@Mixin(GameModeSwitcherScreen.class)
public abstract class GameModeSwitcherMixin {
    @Inject(method = "switchToHoveredGameMode()V", at = @At("HEAD"), cancellable = true)
    private void realisator$localReplayMode(CallbackInfo ci) {
        if (!ReplayManager.isReady()) return;
        // Type imbriqué GameModeIcon est privé dans les mappings Forge 1.20.1.
        // Identifier le champ d'énumération évite un accessor au type inaccessible.
        try {
            Object icon = null;
            for (java.lang.reflect.Field field : GameModeSwitcherScreen.class.getDeclaredFields()) {
                // 'previousHovered' is final; 'currentlyHovered' is mutable.
                // Use modifiers rather than a field name, which gets obfuscated in release builds.
                if (!field.getType().isEnum() || java.lang.reflect.Modifier.isFinal(field.getModifiers())) continue;
                field.setAccessible(true);
                Object candidate = field.get(this);
                if (candidate instanceof Enum<?> enumeration) {
                    String name = enumeration.name();
                    if (name.equals("CREATIVE") || name.equals("SURVIVAL")
                            || name.equals("ADVENTURE") || name.equals("SPECTATOR")) {
                        icon = candidate;
                        break;
                    }
                }
            }
            if (icon instanceof Enum<?> selected) {
                ReplayManager.switchLocalMode(Minecraft.getInstance(), GameType.valueOf(selected.name()));
                ci.cancel();
            }
        } catch (ReflectiveOperationException | SecurityException e) {
            // Ne jamais casser le sélecteur hors replay ; en replay prévenir les logs.
            dev.replayforge.ReplayForge.LOGGER.warn("Cannot read F3+F4 game mode selection", e);
        }
    }
}
