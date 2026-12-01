package dev.replayforge.playback;

import java.util.Collection;
import java.util.Map;

/** Small, deterministic helper for restoring skin properties captured later in a replay. */
public final class RecordedSkinProfiles {
    private RecordedSkinProfiles() {}

    /** Copies a recorded snapshot only when the packet's profile has no textures of its own. */
    public static <K, V> boolean mergeIfMissing(
            K playerId, Collection<V> destination, Map<K, ? extends Collection<V>> recordedSnapshots) {
        if (playerId == null || destination == null || !destination.isEmpty() || recordedSnapshots == null) {
            return false;
        }
        Collection<V> snapshot = recordedSnapshots.get(playerId);
        if (snapshot == null || snapshot.isEmpty()) return false;
        return destination.addAll(snapshot);
    }
}
