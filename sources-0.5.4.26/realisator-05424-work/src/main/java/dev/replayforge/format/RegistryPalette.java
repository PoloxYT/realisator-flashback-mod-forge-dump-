package dev.replayforge.format;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;

/** Stable state-name palette, permitting numeric state ID remapping between mod registry orders. */
public final class RegistryPalette {
    private RegistryPalette() {}

    public static List<String> captureItems() {
        List<String> items = new ArrayList<>();
        for (int i = 0; i < BuiltInRegistries.ITEM.size(); i++) {
            var item = BuiltInRegistries.ITEM.byId(i);
            ResourceLocation loc = item == null ? null : ForgeRegistries.ITEMS.getKey(item);
            items.add(loc == null ? "" : loc.toString());
        }
        return items;
    }

    public static List<String> capture() {
        int size = Block.BLOCK_STATE_REGISTRY.size();
        List<String> result = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            BlockState state = Block.BLOCK_STATE_REGISTRY.byId(i);
            result.add(state == null ? "" : name(state));
        }
        return result;
    }

    private static <T extends Comparable<T>> String propertyValue(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    public static String name(BlockState state) {
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        StringBuilder result = new StringBuilder(key == null ? "minecraft:air" : key.toString());
        List<String> props = new ArrayList<>();
        for (Property<?> prop : state.getProperties()) props.add(prop.getName() + "=" + propertyValue(state, prop));
        if (!props.isEmpty()) result.append('[').append(String.join(",", props)).append(']');
        return result.toString();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static BlockState parse(String text) {
        if (text == null || text.isBlank()) return null;
        int open = text.indexOf('[');
        String id = open < 0 ? text : text.substring(0, open);
        ResourceLocation loc = ResourceLocation.tryParse(id);
        if (loc == null || !ForgeRegistries.BLOCKS.containsKey(loc)) return null;
        Block block = ForgeRegistries.BLOCKS.getValue(loc);
        if (block == null) return null;
        BlockState result = block.defaultBlockState();
        if (open >= 0) {
            if (!text.endsWith("]")) return null;
            String[] properties = text.substring(open + 1, text.length() - 1).split(",");
            for (String item : properties) {
                String[] pair = item.split("=", 2);
                if (pair.length != 2) return null;
                Property p = block.getStateDefinition().getProperty(pair[0]);
                if (p == null) return null;
                Optional value = p.getValue(pair[1]);
                if (value.isEmpty()) return null;
                result = result.setValue(p, (Comparable) value.get());
            }
        }
        return result;
    }
}
