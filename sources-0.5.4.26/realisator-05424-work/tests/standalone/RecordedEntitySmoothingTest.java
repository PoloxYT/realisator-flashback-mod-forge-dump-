import dev.replayforge.playback.RecordedEntityMotion;
import java.util.ArrayList;
import java.util.List;

/** Regression tests for the optional *render-only* temporal filter. */
public class RecordedEntitySmoothingTest {
    private static int assertions;
    private static void verify(boolean ok, String label) {
        assertions++;
        if (!ok) throw new AssertionError(label);
    }
    private static void near(double actual, double expected, double tolerance, String label) {
        verify(Double.isFinite(actual) && Math.abs(actual-expected) <= tolerance,
                label + ": got " + actual + ", expected " + expected);
    }
    private static RecordedEntityMotion.Sample point(double t, double x, double y, double z) {
        return new RecordedEntityMotion.Sample(t, x, y, z, 0, 0);
    }
    private static double speedJitter(RecordedEntityMotion.Track path, int setting) {
        List<Double> speed = new ArrayList<>();
        double step = 1000.0 / 60;
        for (double t=210; t<1600; t+=step) {
            double a=path.sampleSmoothed(t, setting).x();
            double b=path.sampleSmoothed(t+step, setting).x();
            speed.add((b-a) / step);
        }
        double avg = speed.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double var = 0;
        for (double v : speed) var += (v-avg)*(v-avg);
        return Math.sqrt(var / speed.size());
    }
    public static void main(String[] args) {
        var jitter = new ArrayList<RecordedEntityMotion.Sample>();
        for (int i=0; i<40; i++) {
            double dx = i * 0.11 + (i%3==0 ? .037 : i%3==1 ? -.026 : .012);
            jitter.add(point(i*50.0, dx, 0, 0));
        }
        var track = new RecordedEntityMotion.Track(jitter);
        double off = speedJitter(track,0);
        double light = speedJitter(track,1);
        double strong = speedJitter(track,2);
        double maximum = speedJitter(track,3);
        System.out.printf("velocity jitter RMS: off=%.8f light=%.8f strong=%.8f maximum=%.8f%n",
                off,light,strong,maximum);
        verify(maximum < off * 0.75, "maximum materially improves 60 FPS motion smoothness");
        verify(strong < off, "strong improves motion smoothness");
        verify(light < off, "light improves motion smoothness");
        for (int mode=0;mode<=3;mode++) {
            near(track.sampleSmoothed(0,mode).x(),jitter.get(0).x(),1e-10,"first anchor");
            near(track.sampleSmoothed(1950,mode).x(),jitter.get(39).x(),1e-10,"last anchor");
            for (double t=0;t<1950;t+=1000.0/60) {
                var p=track.sampleSmoothed(t,mode);
                verify(Double.isFinite(p.x()) && Double.isFinite(p.y()) && Double.isFinite(p.z()), "all finite positions");
                verify(Double.isFinite(track.walkPhase(t,mode)), "all finite walk phases");
                verify(Float.isFinite(track.walkSpeed(t,mode)), "all finite walk speeds");
            }
        }
        var warp=new RecordedEntityMotion.Track(List.of(point(0,0,0,0),point(50,0.2,0,0),
                point(100,100,0,0),point(150,100.2,0,0)));
        for(int m=1;m<=3;m++) {
            verify(warp.sampleSmoothed(99,m).x()<1,"no smoothing through teleport");
            verify(warp.sampleSmoothed(100,m).x()>99,"teleport remains abrupt");
        }
        var idle=new RecordedEntityMotion.Track(List.of(point(0,0,0,0),point(50,0,0,0),
                point(100,0,0,0),point(1000,2,0,0),point(1050,2,0,0)));
        for(int m=1;m<=3;m++) {
            near(idle.sampleSmoothed(500,m).x(),0,1e-8,"long idle preserved");
        }
        System.out.println("RecordedEntitySmoothingTest passed: "+assertions);
    }
}
