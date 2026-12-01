package test;

import dev.replayforge.edit.*;
import java.util.*;

public final class TimelineUndoRegressionTest {
    private static int assertions;
    private static void check(boolean ok, String message) {
        assertions++;
        if (!ok) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        Timeline.clear();
        Timeline.add(new Keyframe(100, 1,2,3,40,10,0,70,Interp.SMOOTH));
        Timeline.add(new Keyframe(200, 4,5,6,90,10,0,70,Interp.SMOOTH));
        Timeline.addScalar(ScalarTrack.RAIN, new ScalarKey(100,0.5,Interp.LINEAR));
        Timeline.setVisible(ScalarTrack.RAIN.ordinal()+1,true);
        Timeline.inPoint=100; Timeline.outPoint=200;
        Timeline.touch();
        Timeline.State original = Timeline.snapshot();
        Timeline.add(new Keyframe(300,7,8,9,10,5,0,65,Interp.LINEAR));
        Timeline.remove(ScalarTrack.RAIN.ordinal()+1,100);
        Timeline.setCameraInterpolation(Interp.LINEAR);
        Timeline.inPoint=0;
        Timeline.State later = Timeline.snapshot();
        Timeline.restore(original);
        check(Timeline.keyframes().size()==2, "restore camera count");
        check(Timeline.keyframes().get(0).interp()==Interp.SMOOTH, "restore camera interpolation");
        check(Timeline.scalars(ScalarTrack.RAIN).size()==1, "restore scalar");
        check(Timeline.visible(ScalarTrack.RAIN.ordinal()+1), "restore track visibility");
        check(Timeline.inPoint==100 && Timeline.outPoint==200, "restore export markers");
        Timeline.restore(later);
        check(Timeline.keyframes().size()==3, "redo camera count");
        check(Timeline.scalars(ScalarTrack.RAIN).isEmpty(), "redo scalar deletion");
        check(Timeline.current==Interp.LINEAR, "redo interpolation");
        check(Timeline.inPoint==0, "redo marker");
        System.out.println("OK: " + assertions + " state/undo checks passed");
    }
}
