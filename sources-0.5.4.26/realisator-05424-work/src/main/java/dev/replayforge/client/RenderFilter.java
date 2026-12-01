package dev.replayforge.client;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Entités masquées pendant un replay (par type, ou par joueur) et réglage des noms flottants. */
public final class RenderFilter {
    public static final Set<ResourceLocation> hiddenTypes = new HashSet<>();
    public static final Set<UUID> hiddenPlayers = new HashSet<>();
    /** Invisibles uniquement dans les images exportées; restent repérables dans l'éditeur. */
    public static final Set<UUID> exportHiddenPlayers = new HashSet<>();
    public static boolean hideNametags = false;

    private RenderFilter() {}

    public static void reset() {
        hiddenTypes.clear();
        hiddenPlayers.clear();
        exportHiddenPlayers.clear();
        hideNametags = false;
    }

    public static boolean isHidden(Entity e) {
        if (e instanceof Player p) {
            if (!Visuals.players || hiddenPlayers.contains(p.getUUID())) return true;
            if (dev.replayforge.export.Exporter.isRunning() && exportHiddenPlayers.contains(p.getUUID())) return true;
        } else if (!Visuals.entities) {
            return true;
        }
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        return id != null && hiddenTypes.contains(id);
    }
}
