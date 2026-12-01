package dev.replayforge.format;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Sauvegarde facultative des neuf cases locales. Pas de prétention sur les inventaires des joueurs distants. */
public final class InventorySnapshot {
    public long time;
    public String uuid;
    public int selected;
    public List<String> hotbar = new ArrayList<>();

    public InventorySnapshot() {}

    public InventorySnapshot(long time, UUID uuid, int selected, List<ItemStack> items) {
        this.time = time;
        this.uuid = uuid.toString();
        this.selected = selected;
        for (ItemStack stack : items) {
            hotbar.add(stack.isEmpty() ? "" : stack.save(new CompoundTag()).toString());
        }
    }

    public ItemStack getItem(int index) {
        if (hotbar == null || index < 0 || index >= hotbar.size()) return ItemStack.EMPTY;
        String encoded = hotbar.get(index);
        if (encoded == null || encoded.isEmpty()) return ItemStack.EMPTY;
        try {
            return ItemStack.of(TagParser.parseTag(encoded));
        } catch (CommandSyntaxException | RuntimeException ignored) {
            return ItemStack.EMPTY;
        }
    }
}
