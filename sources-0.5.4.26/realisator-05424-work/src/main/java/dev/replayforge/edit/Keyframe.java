package dev.replayforge.edit;

/** Un keyframe caméra : instant du replay (ms), position, orientation, roll, FOV (degrés) et interpolation vers le suivant. */
public record Keyframe(long time, double x, double y, double z, float yaw, float pitch, float roll, float fov, Interp interp) {
    public Keyframe {
        fov = Fov.clamp(fov, Fov.DEFAULT_DEGREES);
    }
}
