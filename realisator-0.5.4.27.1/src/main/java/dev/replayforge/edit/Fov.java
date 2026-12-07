package dev.replayforge.edit;

/** Central validation for camera field-of-view values before they reach Minecraft's projection matrix. */
public final class Fov {
    public static final float MIN_DEGREES = 5.0f;
    public static final float MAX_DEGREES = 170.0f;
    public static final float DEFAULT_DEGREES = 70.0f;

    private Fov() {}

    public static float clamp(double value, double fallback) {
        double safeFallback = Double.isFinite(fallback) ? fallback : DEFAULT_DEGREES;
        double safeValue = Double.isFinite(value) ? value : safeFallback;
        return (float) Math.max(MIN_DEGREES, Math.min(MAX_DEGREES, safeValue));
    }
}
