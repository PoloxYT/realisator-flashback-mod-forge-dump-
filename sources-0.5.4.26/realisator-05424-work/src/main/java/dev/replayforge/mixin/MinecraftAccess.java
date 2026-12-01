package dev.replayforge.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Minecraft.class)
public interface MinecraftAccess {
    @Mutable
    @Accessor("mainRenderTarget")
    void rf$setMainRenderTarget(RenderTarget target);

    @Invoker("tick")
    void rf$tick();
}
