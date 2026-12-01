package test;

import dev.replayforge.edit.*;
import java.util.*;

public class CameraPathRegressionTest {
    static int tests;
    static void approx(double expected, double actual, double tol, String label) {
        tests++;
        if (Math.abs(expected - actual) > tol) throw new AssertionError(label + " expected " + expected + " got " + actual);
    }
    static void check(boolean cond, String label) { tests++; if (!cond) throw new AssertionError(label); }
    static Keyframe key(long time, double x, double y, double z, float yaw, Interp mode) {
        return new Keyframe(time, x, y, z, yaw, 0, 0, 70, mode);
    }
    static double dist(CameraPath.Pose a, CameraPath.Pose b) {
        return Math.hypot(Math.hypot(a.x()-b.x(), a.y()-b.y()), a.z()-b.z());
    }
    public static void main(String[] args) {
        // Strict constant-speed, straight interpolation for LINEAR
        List<Keyframe> linear = List.of(key(0,0,0,0,0,Interp.LINEAR), key(1000,10,0,0,0,Interp.LINEAR), key(2000,10,0,10,0,Interp.LINEAR));
        CameraPath.Pose l250 = CameraPath.sample(linear,250), l500=CameraPath.sample(linear,500), l750=CameraPath.sample(linear,750);
        approx(2.5,l250.x(),1e-8,"linear x quarter");
        approx(5,l500.x(),1e-8,"linear x middle");
        approx(7.5,l750.x(),1e-8,"linear x 3/4");
        approx(0,l500.z(),1e-8,"linear segment is straight");
        approx(10,CameraPath.sample(linear,1500).x(),1e-8,"linear second straight x");
        approx(5,CameraPath.sample(linear,1500).z(),1e-8,"linear second z");
        approx(dist(l250,l500), dist(l500,l750), 1e-8, "linear movement constant speed");
        // Export at 60 FPS must not quantize a 16.666.. ms camera timestamp to 16 ms.
        approx(1.0 / 6.0, CameraPath.sample(linear, 1000.0 / 60.0).x(), 1e-10,
                "sub-millisecond frame time in linear camera path");
        for (int frame = 1; frame < 59; frame++) {
            double t = frame * 1000.0 / 60.0;
            double previous = (frame - 1) * 1000.0 / 60.0;
            approx(1.0 / 6.0, CameraPath.sample(linear, t).x() - CameraPath.sample(linear, previous).x(),
                    1e-10, "no 16ms/17ms camera jitter at frame " + frame);
        }
        Timeline.clear();
        Timeline.addScalar(ScalarTrack.FOV, new ScalarKey(0, 60.0, Interp.LINEAR));
        Timeline.addScalar(ScalarTrack.FOV, new ScalarKey(1000, 90.0, Interp.LINEAR));
        approx(60.5, Timeline.sampleScalar(ScalarTrack.FOV, 1000.0 / 60.0), 1e-9,
                "scalar tracks retain sub-millisecond export timing");
        // Smooth must bend and move at intermediate node, with continuous velocity.
        List<Keyframe> smooth = List.of(key(0,0,0,0,0,Interp.SMOOTH), key(1000,10,0,0,0,Interp.SMOOTH), key(2000,10,0,10,0,Interp.SMOOTH));
        CameraPath.Pose s500=CameraPath.sample(smooth,500);
        check(Math.abs(s500.z()) > 0.01, "smooth path is curved");
        CameraPath.Pose sm = CameraPath.sample(smooth,999), s0=CameraPath.sample(smooth,1000), sp=CameraPath.sample(smooth,1001);
        check(dist(sm,s0)>0.003 && dist(s0,sp)>0.003, "smooth does not pause at keyframe");
        approx(s0.x()-sm.x(),sp.x()-s0.x(),1e-4,"smooth x velocity continuity");
        approx(s0.z()-sm.z(),sp.z()-s0.z(),1e-4,"smooth z velocity continuity");
        // No artificial easing for two-keyframe smooth; should be exactly straight.
        List<Keyframe> two = List.of(key(0,0,0,0,0,Interp.SMOOTH),key(1000,10,0,0,0,Interp.SMOOTH));
        approx(2.5,CameraPath.sample(two,250).x(),1e-8,"two keyframes smooth linear");
        // Yaw unwrap makes 350->10 a +20 degree turn, not a -340 degree turn.
        List<Keyframe> yaw = List.of(key(0,0,0,0,350,Interp.LINEAR),key(1000,10,0,0,10,Interp.LINEAR));
        approx(360,CameraPath.sample(yaw,500).yaw(),1e-4,"yaw shortest arc");
        // Time-aware tangents avoid jumping in velocity when timestamps are unequal.
        List<Keyframe> uneven = List.of(key(0,0,0,0,0,Interp.SMOOTH),key(1000,10,0,0,0,Interp.SMOOTH),key(4000,15,0,10,0,Interp.SMOOTH));
        CameraPath.Pose um=CameraPath.sample(uneven,999),u0=CameraPath.sample(uneven,1000),up=CameraPath.sample(uneven,1001);
        approx(u0.x()-um.x(),up.x()-u0.x(),1e-4,"uneven timing x derivative continuity");
        approx(u0.z()-um.z(),up.z()-u0.z(),1e-4,"uneven timing z derivative continuity");
        check(dist(um,u0)>0.001 && dist(u0,up)>0.001,"uneven timing no pause");
        // Global mode setting updates existing keyframes, but preserves times/poses.
        Timeline.clear();
        for (Keyframe k: smooth) Timeline.add(k);
        Timeline.setCameraInterpolation(Interp.LINEAR);
        check(Timeline.current == Interp.LINEAR, "global mode updated");
        check(Timeline.keyframes().stream().allMatch(k -> k.interp() == Interp.LINEAR),"all existing camera modes updated");
        approx(5,CameraPath.sample(Timeline.keyframes(),500).x(),1e-8,"global mode changes sampling");
        approx(0,CameraPath.sample(Timeline.keyframes(),500).z(),1e-8,"global mode changes curve to line");
        Timeline.setCameraInterpolation(Interp.SMOOTH);
        check(Math.abs(CameraPath.sample(Timeline.keyframes(),500).z())>0.01,"global smooth changes line to curve");
        // Local per-keyframe changes should remain available after global setting.
        Keyframe k=Timeline.keyframes().get(0);
        Timeline.add(new Keyframe(k.time(),k.x(),k.y(),k.z(),k.yaw(),k.pitch(),k.roll(),k.fov(),Interp.LINEAR));
        check(Timeline.keyframes().get(0).interp()==Interp.LINEAR && Timeline.keyframes().get(1).interp()==Interp.SMOOTH,"per-segment modes");
        System.out.println("OK: " + tests + " regression checks passed");
    }
}
