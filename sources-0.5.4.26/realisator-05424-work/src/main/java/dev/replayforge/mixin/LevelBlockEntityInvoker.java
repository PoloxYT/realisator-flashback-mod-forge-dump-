package dev.replayforge.mixin;

import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Invokes Level's protected block-entity tick once per exported 50ms. */
@Mixin(Level.class)
public interface LevelBlockEntityInvoker {
    @Invoker("tickBlockEntities")
    void realisator$tickBlockEntities();
}
