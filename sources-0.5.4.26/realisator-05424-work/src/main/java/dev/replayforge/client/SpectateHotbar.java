package dev.replayforge.client;

import dev.replayforge.playback.ReplayManager;
import dev.replayforge.format.InventorySnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Barre visuelle de la personne suivie. L'équipement actif est bien disponible dans
 * les packets de replay ; les autres slots ne sont montrés que s'ils ont été enregistrés. */
public final class SpectateHotbar {
    private SpectateHotbar() {}
    private static InventorySnapshot cachedSnapshot;
    private static final ItemStack[] cachedStacks = new ItemStack[9];

    public static void render(GuiGraphics gui, Minecraft mc, int frameX, int frameY, int frameW, int frameH) {
        Player target = ReplayManager.spectatedPlayer(mc);
        if (target == null) return;
        int w = 9 * 20 + 4;
        if (frameW < w + 8 || frameH < 65) return;
        int x = frameX + (frameW - w) / 2;
        int y = frameY + frameH - 27;
        InventorySnapshot snapshot = ReplayManager.inventoryAt(target.getUUID(), ReplayManager.timeMs());
        if (snapshot != cachedSnapshot) {
            cachedSnapshot = snapshot;
            for (int i = 0; i < 9; i++) cachedStacks[i] = snapshot == null ? ItemStack.EMPTY : snapshot.getItem(i);
        }
        int selected = snapshot == null ? target.getInventory().selected : snapshot.selected;
        if (selected < 0 || selected > 8) selected = 0;
        gui.fill(x, y, x + w, y + 24, 0xCC161619);
        gui.fill(x, y, x + w, y + 1, 0xFFEB48B5);
        for (int slot = 0; slot < 9; slot++) {
            int sx = x + 2 + slot * 20;
            gui.fill(sx, y + 2, sx + 19, y + 22, slot == selected ? 0xFFEB48B5 : 0xFF36363A);
            gui.fill(sx + 1, y + 3, sx + 18, y + 21, 0xDD1D1D21);
            ItemStack stack = snapshot != null ? cachedStacks[slot] : ItemStack.EMPTY;
            // Ancien replay / joueur distant : seule la main est généralement enregistrée.
            if (slot == selected && (stack == null || stack.isEmpty())) stack = target.getMainHandItem();
            if (!stack.isEmpty()) {
                gui.renderItem(stack, sx + 1, y + 3);
                gui.renderItemDecorations(mc.font, stack, sx + 1, y + 3);
            }
        }
        gui.drawCenteredString(mc.font, target.getName().getString(), frameX + frameW / 2, y - 12, 0xFFEB48B5);
    }
}
