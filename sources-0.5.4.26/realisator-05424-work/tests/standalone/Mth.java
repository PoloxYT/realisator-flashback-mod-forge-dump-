package net.minecraft.util;
public class Mth {
    public static float wrapDegrees(float a) { float x = a % 360.0f; if (x >= 180f) x -= 360f; if (x < -180f) x += 360f; return x; }
}
