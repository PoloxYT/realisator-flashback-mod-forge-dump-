package dev.replayforge.edit;
import java.util.*;
public class BlockOverrides {
    public record Frame(long time, Map<String,String> changes) {}
    public record State(NavigableMap<Long, Map<String,String>> frames, Map<String,String> originals) {}
    private static final NavigableMap<Long, Map<String,String>> FRAMES = new TreeMap<>();
    public static State snapshot() {
        NavigableMap<Long, Map<String,String>> clone = new TreeMap<>();
        FRAMES.forEach((t,v) -> clone.put(t,new HashMap<>(v)));
        return new State(clone,Map.of());
    }
    public static void restore(State state) {
        FRAMES.clear();
        state.frames().forEach((t,v)->FRAMES.put(t,new HashMap<>(v)));
        Timeline.touch();
    }
    public static List<Long> times() { return new ArrayList<>(FRAMES.keySet()); }
    public static Frame get(long t) { return FRAMES.containsKey(t) ? new Frame(t,Map.copyOf(FRAMES.get(t))) : null; }
    public static void remove(long t) { FRAMES.remove(t); Timeline.touch(); }
    public static void putAt(Frame f, long t) { FRAMES.put(t,new HashMap<>(f.changes())); Timeline.touch(); }
    public static void clear() { FRAMES.clear(); Timeline.touch(); }
}
