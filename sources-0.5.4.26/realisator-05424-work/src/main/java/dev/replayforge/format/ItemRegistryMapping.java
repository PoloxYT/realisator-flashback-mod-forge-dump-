package dev.replayforge.format;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * Maps numeric item IDs read from a replay to the registry entries saved
 * when that replay was recorded.
 *
 * The saved name list is indexed by the numeric ID stored in the packet.
 * A null resolved entry means the recording's modded item is unavailable
 * in the current installation and must not silently become another item.
 */
public final class ItemRegistryMapping<T> {
    private final List<String> recordedNames;
    private final List<T> mappedItems;
    private final int changedCount;
    private final int missingCount;

    private ItemRegistryMapping(List<String> recordedNames, List<T> mappedItems,
                                int changedCount, int missingCount) {
        this.recordedNames = Collections.unmodifiableList(new ArrayList<>(recordedNames));
        this.mappedItems = Collections.unmodifiableList(new ArrayList<>(mappedItems));
        this.changedCount = changedCount;
        this.missingCount = missingCount;
    }

    public static <T> ItemRegistryMapping<T> create(List<String> recordedNames,
                                                     Function<String, T> resolver,
                                                     IntFunction<T> currentItemById) {
        Objects.requireNonNull(recordedNames, "recordedNames");
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(currentItemById, "currentItemById");

        List<T> mapped = new ArrayList<>(recordedNames.size());
        int changed = 0;
        int missing = 0;

        for (int id = 0; id < recordedNames.size(); id++) {
            String name = recordedNames.get(id);
            T item = name == null || name.isBlank() ? null : resolver.apply(name);
            mapped.add(item);

            if (item == null) {
                missing++;
            } else if (item != currentItemById.apply(id)) {
                changed++;
            }
        }

        return new ItemRegistryMapping<>(recordedNames, mapped, changed, missing);
    }

    public boolean requiresRemapping() {
        return changedCount > 0 || missingCount > 0;
    }

    public boolean containsId(int id) {
        return id >= 0 && id < mappedItems.size();
    }

    public T itemAt(int id) {
        return containsId(id) ? mappedItems.get(id) : null;
    }

    public String nameAt(int id) {
        return containsId(id) ? recordedNames.get(id) : null;
    }

    public int changedCount() {
        return changedCount;
    }

    public int missingCount() {
        return missingCount;
    }
}
