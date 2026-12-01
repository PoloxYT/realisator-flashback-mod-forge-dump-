package dev.replayforge.edit;

import net.minecraft.util.Mth;

import java.util.List;

/**
 * Échantillonnage de la trajectoire caméra entre keyframes.
 *
 * LINEAR  : segments droits, interpolation strictement affine dans le temps.
 * SMOOTH  : spline cubique C1, vitesse non nulle aux keyframes intermédiaires
 *           (sauf arrêt / demi-tour imposé par les poses).
 * HERMITE : même spline continue, avec des tangentes plus courtes (courbe plus serrée).
 *
 * Toutes les pistes (position, yaw, pitch, roll et FOV) sont échantillonnées au même
 * instant, dans l'aperçu, le rendu du chemin et l'export vidéo.
 */
public final class CameraPath {
    public record Pose(double x, double y, double z, float yaw, float pitch, float roll, float fov) {}

    private static final int N = 7; // x, y, z, yaw, pitch, roll, fov

    private CameraPath() {}

    /** Long-time API retained for editor and existing callers. */
    public static Pose sample(List<Keyframe> keys, long t) {
        return sample(keys, (double) t);
    }

    /** Sub-millisecond camera sampling for deterministic offline exports.
     * Never round the video clock to an integer millisecond before interpolation. */
    public static Pose sample(List<Keyframe> keys, double t) {
        if (!Double.isFinite(t)) throw new IllegalArgumentException("Non-finite camera timestamp");
        int n = keys.size();
        if (n == 0) return null;
        float[] yaw = unwrapYaw(keys);
        if (n == 1 || t <= keys.get(0).time()) return pose(vec(keys.get(0), yaw[0]));
        if (t >= keys.get(n - 1).time()) return pose(vec(keys.get(n - 1), yaw[n - 1]));

        int i = 0;
        while (i < n - 2 && keys.get(i + 1).time() <= t) i++;
        Keyframe a = keys.get(i), b = keys.get(i + 1);
        double dt = Math.max(1.0, (double) b.time() - a.time());
        double u = ((double) t - a.time()) / dt;

        double[] p1 = vec(a, yaw[i]);
        double[] p2 = vec(b, yaw[i + 1]);
        double[] out = new double[N];
        if (a.interp() == Interp.LINEAR) {
            // NE PAS appliquer de smoothstep/easing : la vitesse reste constante
            // et la trajectoire est une droite entre ces deux keyframes.
            lerp(out, p1, p2, u);
        } else {
            // Même tangente de part et d'autre d'une keyframe : continuité C1,
            // au lieu d'une décélération à zéro à chaque point de passage.
            double[] m1 = tangent(keys, yaw, i);
            double[] m2 = tangent(keys, yaw, i + 1);
            // Le mode Hermite conserve un virage plus serré que Smooth, tout
            // en restant continu. Ne modifier ni les temps ni les poses.
            double tension = a.interp() == Interp.HERMITE ? 0.65 : 1.0;
            double u2 = u * u, u3 = u2 * u;
            double h00 = 2.0 * u3 - 3.0 * u2 + 1.0;
            double h10 = u3 - 2.0 * u2 + u;
            double h01 = -2.0 * u3 + 3.0 * u2;
            double h11 = u3 - u2;
            for (int c = 0; c < N; c++) {
                out[c] = h00 * p1[c] + h10 * dt * m1[c] * tension
                        + h01 * p2[c] + h11 * dt * m2[c] * tension;
            }
        }
        return pose(out);
    }

    /**
     * Tangente en unités/seconde-du-replay (en réalité par milliseconde).
     * Pour des keyframes irrégulièrement espacées, la moyenne pondérée des
     * vitesses voisines garde une tangente unique aux deux segments adjacents.
     * Deux keyframes donnent exactement la même droite en Smooth et en Linear.
     */
    private static double[] tangent(List<Keyframe> keys, float[] yaw, int i) {
        int n = keys.size();
        double[] p = vec(keys.get(i), yaw[i]);
        double[] out = new double[N];
        if (i == 0 || i == n - 1) {
            int a = i == 0 ? 0 : n - 2;
            int b = a + 1;
            double[] pa = vec(keys.get(a), yaw[a]);
            double[] pb = vec(keys.get(b), yaw[b]);
            double dt = Math.max(1.0, (double) keys.get(b).time() - keys.get(a).time());
            for (int c = 0; c < N; c++) out[c] = (pb[c] - pa[c]) / dt;
            return out;
        }
        double[] prev = vec(keys.get(i - 1), yaw[i - 1]);
        double[] next = vec(keys.get(i + 1), yaw[i + 1]);
        double before = Math.max(1.0, (double) keys.get(i).time() - keys.get(i - 1).time());
        double after = Math.max(1.0, (double) keys.get(i + 1).time() - keys.get(i).time());
        for (int c = 0; c < N; c++) {
            double velocityBefore = (p[c] - prev[c]) / before;
            double velocityAfter = (next[c] - p[c]) / after;
            out[c] = (velocityBefore * after + velocityAfter * before) / (before + after);
        }
        return out;
    }

    private static Pose pose(double[] v) {
        return new Pose(v[0], v[1], v[2], (float) v[3], (float) v[4], (float) v[5], Fov.clamp(v[6], Fov.DEFAULT_DEGREES));
    }

    private static double[] vec(Keyframe k, float yaw) {
        return new double[]{k.x(), k.y(), k.z(), yaw, k.pitch(), k.roll(), k.fov()};
    }

    private static void lerp(double[] out, double[] a, double[] b, double u) {
        for (int c = 0; c < N; c++) out[c] = a[c] + (b[c] - a[c]) * u;
    }

    /** Pas de rotation à l'envers de 350° à 10° : +20°, pas -340°. */
    private static float[] unwrapYaw(List<Keyframe> keys) {
        float[] yaw = new float[keys.size()];
        for (int i = 0; i < yaw.length; i++) {
            float raw = keys.get(i).yaw();
            yaw[i] = i == 0 ? raw : yaw[i - 1] + Mth.wrapDegrees(raw - yaw[i - 1]);
        }
        return yaw;
    }
}
