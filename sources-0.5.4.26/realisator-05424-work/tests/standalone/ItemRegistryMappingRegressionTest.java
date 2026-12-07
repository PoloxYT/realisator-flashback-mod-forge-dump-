package test;

import dev.replayforge.format.ItemRegistryMapping;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ItemRegistryMappingRegressionTest {
    private static int assertions;

    private static void check(boolean ok, String message) {
        assertions++;
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        // The replay was recorded with mod A before mod B, while the current
        // installation decodes the same numeric slots in the opposite order.
        List<String> recorded = List.of(
                "minecraft:air",
                "mod_a:crystal",
                "mod_b:ingot"
        );
        List<String> current = List.of(
                "minecraft:air",
                "mod_b:ingot",
                "mod_a:crystal"
        );
        Map<String, String> installed = new HashMap<>();
        for (String id : recorded) installed.put(id, new String(id));

        ItemRegistryMapping<String> reordered = ItemRegistryMapping.create(
                recorded, installed::get, current::get
        );
        check(reordered.requiresRemapping(), "changed registry order enables remapping");
        check(reordered.itemAt(1).equals("mod_a:crystal"),
                "recorded ID 1 resolves to mod A's saved item");
        check(reordered.itemAt(2).equals("mod_b:ingot"),
                "recorded ID 2 resolves to mod B's saved item");

        // If a recorded mod is absent, its numeric slot may now decode to an
        // unrelated item. The mapping must retain the missing registry name
        // so playback can show a placeholder instead of that unrelated item.
        List<String> recordedWithMissing = List.of(
                "minecraft:air",
                "mod_missing:ore",
                "mod_b:ingot"
        );
        List<String> currentWithMissing = List.of(
                "minecraft:air",
                "mod_b:ingot",
                "mod_c:widget"
        );
        Map<String, String> installedWithMissing = new HashMap<>();
        installedWithMissing.put("minecraft:air", new String("minecraft:air"));
        installedWithMissing.put("mod_b:ingot", new String("mod_b:ingot"));

        ItemRegistryMapping<String> missing = ItemRegistryMapping.create(
                recordedWithMissing, installedWithMissing::get, currentWithMissing::get
        );
        check(missing.requiresRemapping(), "a missing item also enables remapping");
        check(missing.missingCount() == 1, "one missing recorded item is counted");
        check(missing.itemAt(1) == null, "missing item never resolves to the current unrelated item");
        check("mod_missing:ore".equals(missing.nameAt(1)),
                "original missing item ID remains available for the placeholder");
        check("mod_b:ingot".equals(missing.itemAt(2)),
                "available mod items still resolve by their saved registry names");

        System.out.println("OK: " + assertions + " item-registry checks passed");
    }
}
