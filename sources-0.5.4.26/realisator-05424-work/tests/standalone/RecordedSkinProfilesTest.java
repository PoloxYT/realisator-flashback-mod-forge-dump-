package test;

import dev.replayforge.playback.RecordedSkinProfiles;
import java.util.*;

public final class RecordedSkinProfilesTest {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        UUID player = UUID.fromString("adbb9fdc-8cd9-4e50-b8ad-772287a4b652");
        UUID unknown = UUID.randomUUID();
        Map<UUID, List<String>> snapshots = new HashMap<>();
        snapshots.put(player, List.of("historical-texture-value", "historical-signature"));

        List<String> incomplete = new ArrayList<>();
        check(RecordedSkinProfiles.mergeIfMissing(player, incomplete, snapshots),
                "an incomplete early profile must receive the recorded skin");
        check(incomplete.size() == 2, "all recorded texture properties must be copied");
        check(incomplete.get(0).equals("historical-texture-value"), "texture value must be preserved");
        check(incomplete.get(1).equals("historical-signature"), "texture signature must be preserved");

        List<String> alreadyRecorded = new ArrayList<>(List.of("skin-from-this-packet"));
        check(!RecordedSkinProfiles.mergeIfMissing(player, alreadyRecorded, snapshots),
                "a profile that already has textures must not be overwritten");
        check(alreadyRecorded.size() == 1 && alreadyRecorded.get(0).equals("skin-from-this-packet"),
                "the profile's own recorded skin must win");

        List<String> noSnapshot = new ArrayList<>();
        check(!RecordedSkinProfiles.mergeIfMissing(unknown, noSnapshot, snapshots),
                "unknown players must not receive another player's skin");
        check(noSnapshot.isEmpty(), "unknown profile must remain unchanged");

        System.out.println("RecordedSkinProfilesTest: " + checks + " checks passed");
    }
}
