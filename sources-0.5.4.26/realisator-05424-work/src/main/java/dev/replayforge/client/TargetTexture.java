package dev.replayforge.client;

import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.server.packs.resources.ResourceManager;

/** Expose la texture couleur d'un framebuffer comme texture Minecraft, pour la dessiner avec GuiGraphics#blit. */
final class TargetTexture extends AbstractTexture {
    TargetTexture(int glId) {
        this.id = glId;
    }

    @Override
    public void load(ResourceManager manager) {
    }

    /** La texture appartient au framebuffer : on ne la supprime pas ici. */
    @Override
    public void releaseId() {
    }
}
