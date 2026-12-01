import dev.replayforge.playback.RecordedEntityMotion;
import java.util.List;
import java.util.ArrayList;

public final class RecordedEntityMotionTest {
    static int checks;
    static void check(boolean ok, String label) {
        checks++;
        if (!ok) throw new AssertionError(label);
    }
    static void near(double actual, double expected, double tol, String label) {
        check(Math.abs(actual - expected) <= tol, label + ": got=" + actual + ", expected=" + expected);
    }
    public static void main(String[] args) {
        // Two uniformly moving points must interpolate at real video frame times.
        var two = new RecordedEntityMotion.Track(List.of(
                new RecordedEntityMotion.Sample(0, 0, 0, 0, 0, 0),
                new RecordedEntityMotion.Sample(50, 1, 0, 0, 90, 0)));
        for (int i=0; i<=3; i++) near(two.sample(i*50.0/3).x(), i/3.0, 1e-9, "two-point linear");
        near(two.sample(25).yaw(), 45, 1e-4, "angle interpolation");
        // The recorded local player's tick-catch-up burst:
        // 9046, 9195, 9200, 9204, 9208, 9276 ms.
        var raw = List.of(9046d,9195d,9200d,9204d,9208d,9276d);
        var samples = new ArrayList<RecordedEntityMotion.Sample>();
        for (int i=0; i<raw.size(); i++) samples.add(new RecordedEntityMotion.Sample(raw.get(i), i, 0, 0, 0, 0));
        var burst = new RecordedEntityMotion.Track(samples);
        check(burst.correctedBursts() == 3, "three short catch-up intervals recognized");
        check(burst.redistributedSamples() >= 3, "catch-up samples spread");
        double prev = -1;
        for (int t=9046; t<=9276; t+=4) {
            double v = burst.sample(t).x();
            check(v >= prev-1e-9, "monotone movement");
            prev = v;
        }
        // Never invent movement through long periods of rest.
        var idle = new RecordedEntityMotion.Track(List.of(
                new RecordedEntityMotion.Sample(0,0,0,0,0,0),
                new RecordedEntityMotion.Sample(1000,1,0,0,0,0)));
        near(idle.sample(500).x(), 0, 1e-8, "stationary long gap");
        near(idle.sample(975).x(), .5, 1e-8, "recent activity begins");
        // Large teleports must not travel through the map.
        var warp = new RecordedEntityMotion.Track(List.of(
                new RecordedEntityMotion.Sample(0,0,0,0,0,0),
                new RecordedEntityMotion.Sample(50,100,0,0,0,0)));
        near(warp.sample(25).x(),0,1e-8,"warp is discrete");
        // Smooth shapes must not oscillate outside their recorded samples.
        var monotone = new RecordedEntityMotion.Track(List.of(
                new RecordedEntityMotion.Sample(0,0,0,0,0,0),
                new RecordedEntityMotion.Sample(50,1,0,0,0,0),
                new RecordedEntityMotion.Sample(100,2,0,0,0,0),
                new RecordedEntityMotion.Sample(150,2,0,0,0,0)));
        for (int t=0; t<=150; t++) check(monotone.sample(t).x()>=0 && monotone.sample(t).x()<=2,"no overshoot");
        System.out.println("RecordedEntityMotion tests OK: " + checks);
    }
}
