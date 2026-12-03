package dev.replayforge.edit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;

/** Keyframes du replay ouvert (caméra + pistes de valeurs), points d'entrée/sortie et interpolation par défaut. */
public final class Timeline {
    private static final List<Keyframe> KEYS = new ArrayList<>();
    private static long revision;
    public static void touch() { revision++; }
    public static long revision() { return revision; }

    /** Immutable deep snapshot for Undo/Redo and non-destructive keyframe edits. */
    public record State(List<Keyframe> camera, EnumMap<ScalarTrack, List<ScalarKey>> scalars,
                        BlockOverrides.State blocks, boolean[] enabled, boolean[] visible,
                        long inPoint, long outPoint, Interp interpolation) {}
    public static State snapshot() {
        EnumMap<ScalarTrack, List<ScalarKey>> copies = new EnumMap<>(ScalarTrack.class);
        for (ScalarTrack track : ScalarTrack.values()) copies.put(track, new ArrayList<>(SCALARS.get(track)));
        return new State(new ArrayList<>(KEYS), copies, BlockOverrides.snapshot(),
                ENABLED.clone(), VISIBLE.clone(), inPoint, outPoint, current);
    }
    public static void restore(State state) {
        KEYS.clear(); KEYS.addAll(state.camera());
        for (ScalarTrack track : ScalarTrack.values()) {
            SCALARS.get(track).clear();
            SCALARS.get(track).addAll(state.scalars().get(track));
        }
        BlockOverrides.restore(state.blocks());
        System.arraycopy(state.enabled(), 0, ENABLED, 0, ENABLED.length);
        System.arraycopy(state.visible(), 0, VISIBLE, 0, VISIBLE.length);
        inPoint = state.inPoint(); outPoint = state.outPoint(); current = state.interpolation();
        touch();
    }
    private static final EnumMap<ScalarTrack, List<ScalarKey>> SCALARS = new EnumMap<>(ScalarTrack.class);
    public static long inPoint = -1;
    public static long outPoint = -1;
    public static Interp current = Interp.SMOOTH;

    /**
     * Validate persisted export markers once the replay duration is known.
     * Markers are either unset (-1) or inside [0, duration]. If both are set,
     * keep a usable interval of at least 50 ms whenever the replay permits it.
     * This prevents a stale sidecar from poisoning every subsequent replay open.
     */
    public static boolean clampRangeToDuration(long duration) {
        long max = Math.max(0L, duration);
        long nextIn = clampMarker(inPoint, max);
        long nextOut = clampMarker(outPoint, max);

        if (max == 0L) {
            nextIn = nextOut = -1L;
        } else if (nextIn >= 0L && nextOut >= 0L) {
            if (nextOut <= nextIn) {
                nextIn = nextOut = -1L;
            } else {
                long minSpan = Math.min(50L, max);
                if (nextOut - nextIn < minSpan) {
                    if (nextIn <= max - minSpan) nextOut = nextIn + minSpan;
                    else {
                        nextOut = max;
                        nextIn = max - minSpan;
                    }
                }
            }
        }

        if (nextIn == inPoint && nextOut == outPoint) return false;
        inPoint = nextIn;
        outPoint = nextOut;
        touch();
        return true;
    }

    /** Discard invalid negative sentinels and reversed marker pairs during sidecar loading. */
    public static boolean sanitizeRangeMarkers() {
        long nextIn = inPoint < -1L ? -1L : inPoint;
        long nextOut = outPoint < -1L ? -1L : outPoint;
        if (nextIn >= 0L && nextOut >= 0L && nextOut <= nextIn) {
            nextIn = nextOut = -1L;
        }
        if (nextIn == inPoint && nextOut == outPoint) return false;
        inPoint = nextIn;
        outPoint = nextOut;
        touch();
        return true;
    }

    private static long clampMarker(long marker, long max) {
        return marker < 0L ? -1L : Math.min(marker, max);
    }

    /**
     * Visible export-range handles. Explicit markers remain visible even when
     * fewer than two camera keyframes exist (Exporter.range() is then null).
     * With no explicit markers, preserve the normal keyframe-derived range.
     */
    public static long[] visibleRange(long duration) {
        long max = Math.max(0L, duration);
        if (max == 0L) return new long[]{0L, 0L};

        long start = KEYS.size() >= 2 ? KEYS.get(0).time() : 0L;
        long end = KEYS.size() >= 2 ? KEYS.get(KEYS.size() - 1).time() : max;

        if (inPoint >= 0L) start = Math.min(inPoint, max);
        if (outPoint >= 0L) end = Math.min(outPoint, max);

        start = Math.max(0L, Math.min(start, max));
        end = Math.max(0L, Math.min(end, max));
        if (end <= start) return new long[]{0L, max};
        return new long[]{start, end};
    }
    public static final int BLOCK_TRACK = 1 + ScalarTrack.values().length;
    private static final boolean[] ENABLED = new boolean[2 + ScalarTrack.values().length];
    private static final boolean[] VISIBLE = new boolean[2 + ScalarTrack.values().length];

    static {
        java.util.Arrays.fill(ENABLED, true);
        VISIBLE[0] = true;
    }

    static {
        for (ScalarTrack t : ScalarTrack.values()) SCALARS.put(t, new ArrayList<>());
    }

    private Timeline() {}

    public static List<Keyframe> keyframes() { return Collections.unmodifiableList(KEYS); }

    /**
     * Choisir une interpolation globale doit réellement modifier la trajectoire
     * existante : auparavant 'Default interpolation' ne modifiait que les FUTURS
     * points, donnant l'impression que Linear et Smooth étaient identiques.
     * L'utilisateur peut toujours personnaliser un segment via son keyframe.
     */
    public static void setCameraInterpolation(Interp interpolation) {
        if (interpolation == null) return;
        current = interpolation;
        touch();
        for (int i = 0; i < KEYS.size(); i++) {
            Keyframe k = KEYS.get(i);
            if (k.interp() != interpolation) {
                KEYS.set(i, new Keyframe(k.time(), k.x(), k.y(), k.z(),
                        k.yaw(), k.pitch(), k.roll(), k.fov(), interpolation));
            }
        }
    }

    public static List<ScalarKey> scalars(ScalarTrack t) { return Collections.unmodifiableList(SCALARS.get(t)); }

    public static void add(Keyframe k) {
        KEYS.removeIf(o -> Math.abs(o.time() - k.time()) < 50);
        KEYS.add(k);
        KEYS.sort(Comparator.comparingLong(Keyframe::time));
        touch();
    }

    public static void addScalar(ScalarTrack t, ScalarKey k) {
        List<ScalarKey> l = SCALARS.get(t);
        l.removeIf(o -> Math.abs(o.time() - k.time()) < 50);
        l.add(k);
        l.sort(Comparator.comparingLong(ScalarKey::time));
        touch();
    }

    /** Valeur de la piste à l'instant t, ou null si la piste est vide. */
    public static Double sampleScalar(ScalarTrack t, long time) {
        return sampleScalar(t, (double) time);
    }

    /** Accurate sub-tick evaluation during offline rendering. */
    public static Double sampleScalar(ScalarTrack t, double time) {
        if (!Double.isFinite(time)) throw new IllegalArgumentException("Non-finite scalar timestamp");
        if (!ENABLED[t.ordinal() + 1]) return null;
        List<ScalarKey> l = SCALARS.get(t);
        if (l.isEmpty()) return null;
        if (time <= l.get(0).time()) return l.get(0).value();
        ScalarKey last = l.get(l.size() - 1);
        if (time >= last.time()) return last.value();
        int i = 0;
        while (i < l.size() - 2 && l.get(i + 1).time() <= time) i++;
        ScalarKey a = l.get(i), b = l.get(i + 1);
        double u = (double) (time - a.time()) / Math.max(1, b.time() - a.time());
        if (a.interp() != Interp.LINEAR) u = u * u * (3 - 2 * u);
        return a.value() + (b.value() - a.value()) * u;
    }

    /** Supprime le keyframe (toutes pistes confondues) le plus proche de l'instant donné. */
    public static boolean removeNearest(long t) {
        Keyframe bestCam = null;
        for (Keyframe k : KEYS) {
            if (bestCam == null || Math.abs(k.time() - t) < Math.abs(bestCam.time() - t)) bestCam = k;
        }
        ScalarTrack bestTrack = null;
        ScalarKey bestKey = null;
        for (ScalarTrack tr : ScalarTrack.values()) {
            for (ScalarKey k : SCALARS.get(tr)) {
                if (bestKey == null || Math.abs(k.time() - t) < Math.abs(bestKey.time() - t)) {
                    bestKey = k;
                    bestTrack = tr;
                }
            }
        }
        long dc = bestCam == null ? Long.MAX_VALUE : Math.abs(bestCam.time() - t);
        long ds = bestKey == null ? Long.MAX_VALUE : Math.abs(bestKey.time() - t);
        if (bestCam == null && bestKey == null) return false;
        if (dc <= ds) { touch(); return KEYS.remove(bestCam); }
        touch(); return SCALARS.get(bestTrack).remove(bestKey);
    }

    // ---- accès générique par piste : 0 = caméra, 1..3 = ScalarTrack.values()[piste - 1]

    public static int trackCount() { return 2 + ScalarTrack.values().length; }

    public static List<Long> times(int track) {
        List<Long> out = new ArrayList<>();
        if (track == 0) for (Keyframe k : KEYS) out.add(k.time());
        else if (track == BLOCK_TRACK) out.addAll(BlockOverrides.times());
        else for (ScalarKey k : SCALARS.get(ScalarTrack.values()[track - 1])) out.add(k.time());
        return out;
    }

    /** Tous les instants de keyframe, toutes pistes confondues, triés et sans doublon. */
    public static long[] allTimes() {
        java.util.TreeSet<Long> set = new java.util.TreeSet<>();
        for (int t = 0; t < trackCount(); t++) set.addAll(times(t));
        long[] out = new long[set.size()];
        int i = 0;
        for (long v : set) out[i++] = v;
        return out;
    }

    public static Object get(int track, long time) {
        if (track == 0) {
            for (Keyframe k : KEYS) if (k.time() == time) return k;
        } else if (track == BLOCK_TRACK) return BlockOverrides.get(time);
        else {
            for (ScalarKey k : SCALARS.get(ScalarTrack.values()[track - 1])) if (k.time() == time) return k;
        }
        return null;
    }

    public static boolean remove(int track, long time) {
        if (track == 0) { boolean changed = KEYS.removeIf(k -> k.time() == time); if (changed) touch(); return changed; }
        if (track == BLOCK_TRACK) {
            boolean found = BlockOverrides.get(time) != null;
            BlockOverrides.remove(time);
            return found;
        }
        boolean changed = SCALARS.get(ScalarTrack.values()[track - 1]).removeIf(k -> k.time() == time);
        if (changed) touch();
        return changed;
    }

    public static Object take(int track, long time) {
        Object o = get(track, time);
        if (o != null) remove(track, time);
        return o;
    }

    /** Insère une copie du keyframe (caméra ou valeur) à un nouvel instant. */
    public static void putAt(int track, Object key, long time) {
        if (key instanceof Keyframe k) {
            add(new Keyframe(time, k.x(), k.y(), k.z(), k.yaw(), k.pitch(), k.roll(), k.fov(), k.interp()));
        } else if (key instanceof ScalarKey s) {
            addScalar(ScalarTrack.values()[track - 1], new ScalarKey(time, s.value(), s.interp()));
        } else if (key instanceof BlockOverrides.Frame b) {
            BlockOverrides.putAt(b, time);
        }
    }

    public static boolean enabled(int track) { return ENABLED[track]; }

    public static void setEnabled(int track, boolean v) { if (ENABLED[track] != v) { ENABLED[track] = v; touch(); } }

    /** Une piste est visible si elle a été ajoutée par l'utilisateur ou si elle contient des keyframes. */
    public static boolean visible(int track) { return VISIBLE[track] || !times(track).isEmpty(); }

    public static void setVisible(int track, boolean v) { if (VISIBLE[track] != v) { VISIBLE[track] = v; touch(); } }

    /** Retire la piste de la timeline avec tous ses keyframes. */
    public static void removeTrack(int track) {
        if (track == 0) KEYS.clear();
        else if (track == BLOCK_TRACK) BlockOverrides.clear();
        else SCALARS.get(ScalarTrack.values()[track - 1]).clear();
        VISIBLE[track] = false;
        touch();
    }

    public static String trackName(int track) {
        return track == 0 ? "Camera" : track == BLOCK_TRACK ? "Block override" : ScalarTrack.values()[track - 1].label;
    }

    public static void clear() {
        java.util.Arrays.fill(ENABLED, true);
        java.util.Arrays.fill(VISIBLE, false);
        VISIBLE[0] = true;
        KEYS.clear();
        BlockOverrides.clear();
        for (List<ScalarKey> l : SCALARS.values()) l.clear();
        inPoint = outPoint = -1;
        touch();
    }
}
