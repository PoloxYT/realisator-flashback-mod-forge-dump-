package dev.replayforge.mixin;

import net.minecraft.world.entity.WalkAnimationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Restores vanilla limb animation state after each offline render. */
@Mixin(WalkAnimationState.class)
public interface WalkAnimationStateAccess {
    @Accessor("speedOld") float realisator$getOldSpeed();
    @Accessor("speedOld") void realisator$setOldSpeed(float value);
    @Accessor("speed") float realisator$getSpeed();
    @Accessor("speed") void realisator$setSpeed(float value);
    @Accessor("position") float realisator$getPosition();
    @Accessor("position") void realisator$setPosition(float value);
}
