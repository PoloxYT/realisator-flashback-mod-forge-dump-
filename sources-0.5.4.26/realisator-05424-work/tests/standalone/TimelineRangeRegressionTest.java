package test;

import dev.replayforge.edit.Timeline;
import dev.replayforge.edit.Keyframe;
import dev.replayforge.edit.Interp;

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

        // The editor must keep explicit range handles interactive with zero or one camera keyframe.
        Timeline.clear();
        range(250, -1);
        long[] visible = Timeline.visibleRange(1000);
        check(visible[0] == 250 && visible[1] == 1000, "in marker remains visible with no camera keyframes");

        range(-1, 700);
        visible = Timeline.visibleRange(1000);
        check(visible[0] == 0 && visible[1] == 700, "out marker remains visible with no camera keyframes");

        range(200, 800);
        visible = Timeline.visibleRange(1000);
        check(visible[0] == 200 && visible[1] == 800, "both explicit markers remain visible with no camera keyframes");

        Timeline.clear();
        Timeline.add(new Keyframe(300, 0, 0, 0, 0, 0, 0, 70, Interp.SMOOTH));
        visible = Timeline.visibleRange(1000);
        check(visible[0] == 0 && visible[1] == 1000, "one keyframe without markers keeps the full replay range");

        Timeline.clear();
        Timeline.add(new Keyframe(200, 0, 0, 0, 0, 0, 0, 70, Interp.SMOOTH));
        Timeline.add(new Keyframe(800, 0, 0, 0, 0, 0, 0, 70, Interp.SMOOTH));
        visible = Timeline.visibleRange(1000);
        check(visible[0] == 200 && visible[1] == 800, "two keyframes define the default visible range");

        // Regression: a lone IN marker at the replay end used to force the
        // OUT boundary to stay at duration because of the mandatory 50ms span.
        Timeline.clear();
        range(1000, -1);
        visible = Timeline.visibleRange(1000);
        check(visible[0] == 950 && visible[1] == 1000,
                "IN at replay end is normalized to a movable 50ms interval");
        Timeline.moveRangeEnd(500, 1000);
        check(Timeline.inPoint == 450 && Timeline.outPoint == 500,
                "moving OUT left also shifts IN left instead of pinning OUT at duration");

        // Same failure when the lone IN marker lies after the last camera keyframe.
        Timeline.clear();
        Timeline.add(new Keyframe(200, 0, 0, 0, 0, 0, 0, 70, Interp.SMOOTH));
        Timeline.add(new Keyframe(800, 0, 0, 0, 0, 0, 0, 70, Interp.SMOOTH));
        range(900, -1);
        visible = Timeline.visibleRange(1000);
        check(visible[0] == 900 && visible[1] == 1000,
                "late IN marker extends default range to replay end");
        Timeline.moveRangeEnd(700, 1000);
        check(Timeline.inPoint == 650 && Timeline.outPoint == 700,
                "OUT remains movable when IN is later than the final camera keyframe");

        // Setting either marker through a shortcut must preserve a valid interval.
        Timeline.clear();
        Timeline.setInPoint(1000, 1000);
        check(Timeline.inPoint == 950 && Timeline.outPoint == 1000,
                "setting IN at duration clamps to a valid interval");
        Timeline.setOutPoint(400, 1000);
        check(Timeline.inPoint == 350 && Timeline.outPoint == 400,
                "setting OUT before IN shifts IN back instead of creating an inverted range");

        System.out.println("OK: " + assertions + " export-range checks passed");
    }
}
