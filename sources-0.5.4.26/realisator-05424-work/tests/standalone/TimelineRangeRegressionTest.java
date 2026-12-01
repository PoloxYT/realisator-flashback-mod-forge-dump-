package test;

import dev.replayforge.edit.Timeline;

public final class TimelineRangeRegressionTest {
    private static int assertions;

    private static void check(boolean ok, String message) {
        assertions++;
        if (!ok) throw new AssertionError(message);
    }

    private static void range(long in, long out) {
        Timeline.inPoint = in;
        Timeline.outPoint = out;
    }

    public static void main(String[] args) {
        Timeline.clear();

        range(-99, 500);
        check(Timeline.sanitizeRangeMarkers(), "invalid negative sentinel sanitized");
        check(Timeline.inPoint == -1 && Timeline.outPoint == 500, "negative marker becomes unset");

        range(900, 1500);
        check(Timeline.clampRangeToDuration(1000), "out marker beyond duration clamped");
        check(Timeline.inPoint == 900 && Timeline.outPoint == 1000, "range clamped to replay end");

        range(990, 995);
        Timeline.clampRangeToDuration(1000);
        check(Timeline.inPoint == 950 && Timeline.outPoint == 1000, "short interval expanded at replay end");

        range(100, 101);
        Timeline.clampRangeToDuration(1000);
        check(Timeline.inPoint == 100 && Timeline.outPoint == 150, "short interval expanded forward");

        range(700, 200);
        Timeline.clampRangeToDuration(1000);
        check(Timeline.inPoint == -1 && Timeline.outPoint == -1, "reversed interval reset");

        range(Long.MAX_VALUE, Long.MAX_VALUE);
        Timeline.clampRangeToDuration(1000);
        check(Timeline.inPoint == -1 && Timeline.outPoint == -1, "equal extreme markers reset safely");

        range(10, 20);
        Timeline.clampRangeToDuration(0);
        check(Timeline.inPoint == -1 && Timeline.outPoint == -1, "zero-duration replay clears range");

        range(0, 100);
        Timeline.clampRangeToDuration(20);
        check(Timeline.inPoint == 0 && Timeline.outPoint == 20, "duration shorter than 50ms remains valid");

        range(200, -1);
        Timeline.clampRangeToDuration(100);
        check(Timeline.inPoint == 100 && Timeline.outPoint == -1, "single marker clamped");

        System.out.println("OK: " + assertions + " export-range checks passed");
    }
}
