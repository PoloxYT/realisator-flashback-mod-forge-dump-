package dev.replayforge.playback;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Pure offline camera-time sampling of an entity whose movement was recorded
 * with absolute positions (in particular the local player's synthesized
 * ClientboundTeleportEntityPacket stream).
 *
 * Packet timestamps use wall time. If a stalled client catches up several
 * ticks at once, consecutive movement packets may be timestamped only a few
 * milliseconds apart. We locally smooth their timestamps against a 20 TPS
 * cadence, while keeping the original packet playback and simulation untouched.
 *
 * Sampling uses a shape-preserving cubic (PCHIP) for position, with a linear
 * fallback across discontinuous teleports. This is a render-only overlay:
 * the caller must restore the entity state immediately after renderLevel().
 */
public final class RecordedEntityMotion {
    private RecordedEntityMotion() {}

    public record Sample(double timeMs, double x, double y, double z, float yaw, float pitch) {}
    public record Pose(double x, double y, double z, float yaw, float pitch) {}

    public static final class Track {
        private final Sample[] samples;
        private final double[] times;
        private final double[][] slopes;
        private final double[] pathDistance;
        // Discontinuities must never be blurred: genuine teleports and periods
        // without movement packets are kept separate from ordinary motion.
        private final double[] filterBreaks;
        private static final double[] FILTER_SIGMA_MS = {0.0, 17.0, 33.0, 55.0};
        private static final double NEAR = Math.exp(-0.5);
        private static final double FAR = Math.exp(-2.0);
        private final int correctedBursts;
        private final int redistributedSamples;

        public Track(List<Sample> input) {
            if (input == null || input.isEmpty()) throw new IllegalArgumentException("No entity movement samples");
            List<Sample> sorted = new ArrayList<>(input);
            sorted.sort(Comparator.comparingDouble(Sample::timeMs));
            samples = sorted.toArray(new Sample[0]);
            times = new double[samples.length];
            for (int i = 0; i < samples.length; i++) times[i] = samples[i].timeMs();
            int bursts = 0, redistributed = 0;
            for (int k = 1; k < times.length; k++)
                if (times[k] - times[k - 1] < 25.0) bursts++;
            // LocalPlayer positions are synthesized once per Minecraft tick,
            // but the recorder stamps them with wall-clock milliseconds.
            // A lag spike may compress four distinct ticks into 13 ms, or
            // leave normal packets spaced by 35/65 ms. Build a robust local
            // 20 TPS estimate from seven neighbouring samples, and blend it
            // with the raw time so event synchronisation stays close (<100ms
            // for the supplied 2026-10-27 replay). The median resists bursts
            // without retiming the entire 40-second recording.
            int start = 0;
            while (start < times.length) {
                int end = start;
                while (end + 1 < times.length) {
                    double gap = samples[end+1].timeMs() - samples[end].timeMs();
                    double dist = Math.sqrt(sq(samples[end+1].x() - samples[end].x())
                            + sq(samples[end+1].y() - samples[end].y())
                            + sq(samples[end+1].z() - samples[end].z()));
                    if (gap > 180.0 || dist > 8.0) break;
                    end++;
                }
                for (int j = start; j <= end; j++) {
                    int from = Math.max(start, j - 3), to = Math.min(end, j + 3);
                    double[] estimates = new double[to - from + 1];
                    for (int k = from; k <= to; k++)
                        estimates[k - from] = samples[k].timeMs() + (j - k) * 50.0;
                    java.util.Arrays.sort(estimates);
                    int middle = estimates.length / 2;
                    double target = estimates.length % 2 == 0
                            ? (estimates[middle - 1] + estimates[middle]) / 2.0
                            : estimates[middle];
                    double corrected = 0.8 * target + 0.2 * samples[j].timeMs();
                    if (Math.abs(corrected - times[j]) >= 1.0) redistributed++;
                    times[j] = corrected;
                }
                start = end + 1;
            }
            // Guarantee strictly increasing sample times, including duplicated
            // timestamps at the very beginning/end of a recording.
            for (int k = 1; k < times.length; k++)
                if (times[k] <= times[k - 1] + 5.0) times[k] = times[k - 1] + 5.0;
            correctedBursts = bursts;
            redistributedSamples = redistributed;

            List<Double> discontinuities = new ArrayList<>();
            for (int k = 1; k < samples.length; k++) {
                double gap = times[k] - times[k - 1];
                double distance = Math.sqrt(sq(samples[k].x() - samples[k - 1].x())
                        + sq(samples[k].y() - samples[k - 1].y())
                        + sq(samples[k].z() - samples[k - 1].z()));
                if (distance > 8.0) discontinuities.add(times[k]);
                else if (gap > 250.0) discontinuities.add(times[k] - 50.0);
            }
            filterBreaks = new double[discontinuities.size()];
            for (int k = 0; k < filterBreaks.length; k++) filterBreaks[k] = discontinuities.get(k);

            pathDistance = new double[samples.length];
            for (int k = 1; k < samples.length; k++) {
                double dx = samples[k].x() - samples[k - 1].x();
                double dz = samples[k].z() - samples[k - 1].z();
                double full = Math.sqrt(sq(dx) + sq(dz) + sq(samples[k].y()-samples[k-1].y()));
                pathDistance[k] = pathDistance[k-1] + (full > 8 ? 0 : Math.sqrt(sq(dx) + sq(dz)));
            }
            slopes = new double[3][samples.length];
            for (int axis = 0; axis < 3; axis++) {
                double[] values = new double[samples.length];
                for (int k = 0; k < samples.length; k++) values[k] = coord(samples[k], axis);
                computeSlopes(values, times, slopes[axis]);
            }
        }

        public int sampleCount() { return samples.length; }
        public int correctedBursts() { return correctedBursts; }
        public int redistributedSamples() { return redistributedSamples; }
        public double sampleTime(int index) { return times[index]; }
        public boolean contains(double timeMs) { return timeMs >= times[0] && timeMs <= times[times.length-1]; }

        /** Limb phase directly from travelled distance, not from the host/client tick speed. */
        public double walkPhase(double timeMs) { return pathAt(timeMs) * 4.0; }

        /** The limb phase is filtered by the same temporal window as the body. */
        public double walkPhase(double timeMs, int smoothing) {
            if (smoothing <= 0) return walkPhase(timeMs);
            return filteredPath(timeMs, smoothing) * 4.0;
        }

        /** 20 ticks/sec times ~4 animation units per horizontal block. */
        public float walkSpeed(double timeMs) { return walkSpeed(timeMs, 0); }

        public float walkSpeed(double timeMs, int smoothing) {
            // A wider centred window removes the 20 TPS saw-tooth from limb
            // speed without changing video-clock time or animation phase.
            double halfWindow = smoothing <= 0 ? 8.0 : 24.0;
            double start = Math.max(times[0], timeMs - halfWindow);
            double end = Math.min(times[times.length - 1], timeMs + halfWindow);
            if (end <= start) return 0;
            double startDistance = smoothing <= 0 ? pathAt(start) : filteredPath(start, smoothing);
            double endDistance = smoothing <= 0 ? pathAt(end) : filteredPath(end, smoothing);
            double metresPerTick = Math.max(0.0, endDistance - startDistance) * 50.0 / (end - start);
            return (float) Math.max(0.0, Math.min(1.25, metresPerTick * 4.0));
        }

        /**
         * Gaussian convolution at constant *video time*, applied to the exact
         * recorded trajectory only during rendering. It smooths velocity jumps
         * at the 20 TPS packet boundaries. In particular, it must NOT be an
         * ease-in/ease-out on every 50ms interval: that creates new pauses.
         * The filter is symmetric (no directional lag) and refuses to mix
         * poses across genuine teleports, despawns and long idle gaps.
         */
        public Pose sampleSmoothed(double timeMs, int smoothing) {
            if (smoothing <= 0 || !contains(timeMs)) return sample(timeMs);
            double sigma = sigma(smoothing);
            Pose centre = sample(timeMs);
            double[] offsets = {0.0, -sigma, sigma, -2*sigma, 2*sigma};
            double[] weights = {1.0, NEAR, NEAR, FAR, FAR};
            double sum = 0, x = 0, y = 0, z = 0, yaw = 0, pitch = 0;
            int segment = segmentAt(timeMs);
            for (int i = 0; i < offsets.length; i++) {
                double t = timeMs + offsets[i];
                if (!contains(t) || segmentAt(t) != segment) continue;
                Pose v = sample(t);
                double w = weights[i];
                sum += w;
                x += w * v.x(); y += w * v.y(); z += w * v.z();
                yaw += w * (centre.yaw() + Math.IEEEremainder(v.yaw() - centre.yaw(), 360.0));
                pitch += w * v.pitch();
            }
            if (sum == 0) return centre;
            // Anchor the exact pose at the beginning/end of a track and on
            // either side of a teleport/gap. Otherwise a symmetric filter
            // truncated at a boundary would "anticipate" the first movement.
            double blend = edgeBlend(timeMs, sigma);
            return new Pose(
                    centre.x() + (x/sum - centre.x()) * blend,
                    centre.y() + (y/sum - centre.y()) * blend,
                    centre.z() + (z/sum - centre.z()) * blend,
                    (float) (centre.yaw() + (yaw/sum - centre.yaw()) * blend),
                    (float) (centre.pitch() + (pitch/sum - centre.pitch()) * blend));
        }

        private double filteredPath(double timeMs, int smoothing) {
            double sigma = sigma(smoothing);
            double[] offsets = {0.0, -sigma, sigma, -2*sigma, 2*sigma};
            double[] weights = {1.0, NEAR, NEAR, FAR, FAR};
            double sum = 0, path = 0;
            int segment = segmentAt(timeMs);
            for (int i = 0; i < offsets.length; i++) {
                double t = timeMs + offsets[i];
                if (!contains(t) || segmentAt(t) != segment) continue;
                path += weights[i] * pathAt(t);
                sum += weights[i];
            }
            double original = pathAt(timeMs);
            return sum > 0.0 ? original + (path / sum - original) * edgeBlend(timeMs, sigma) : original;
        }

        private double edgeBlend(double timeMs, double sigma) {
            double nearest = Math.min(Math.max(0.0, timeMs - times[0]),
                    Math.max(0.0, times[times.length - 1] - timeMs));
            int segment = segmentAt(timeMs);
            if (segment > 0)
                nearest = Math.min(nearest, Math.max(0.0, timeMs - filterBreaks[segment - 1]));
            if (segment < filterBreaks.length)
                nearest = Math.min(nearest, Math.max(0.0, filterBreaks[segment] - timeMs));
            double amount = Math.min(1.0, nearest / (2.0 * sigma));
            return amount * amount * (3.0 - 2.0 * amount);
        }

        private static double sigma(int smoothing) {
            return FILTER_SIGMA_MS[Math.max(0, Math.min(FILTER_SIGMA_MS.length - 1, smoothing))];
        }

        private int segmentAt(double timeMs) {
            int low = 0, high = filterBreaks.length;
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (timeMs >= filterBreaks[mid]) low = mid + 1;
                else high = mid;
            }
            return low;
        }

        private double pathAt(double timeMs) {
            if (timeMs <= times[0]) return 0.0;
            if (timeMs >= times[times.length-1]) return pathDistance[times.length-1];
            int lo=0, hi=times.length-1;
            while(lo+1<hi){int m=(lo+hi)>>>1; if(times[m]<=timeMs) lo=m; else hi=m;}
            double span=times[lo+1]-times[lo];
            double u=(timeMs-times[lo])/span;
            if (span>250.0) u = Math.max(0.0,Math.min(1.0,(timeMs-(times[lo+1]-50.0))/50.0));
            if (Math.sqrt(sq(samples[lo+1].x()-samples[lo].x())
                        +sq(samples[lo+1].y()-samples[lo].y())
                        +sq(samples[lo+1].z()-samples[lo].z()))>8.0) u=0;
            return pathDistance[lo]+(pathDistance[lo+1]-pathDistance[lo])*u;
        }


        public Pose sample(double timeMs) {
            if (timeMs <= times[0]) return pose(samples[0]);
            int n = samples.length;
            if (timeMs >= times[n - 1]) return pose(samples[n - 1]);
            int low = 0, high = n - 1;
            while (low + 1 < high) {
                int mid = (low + high) >>> 1;
                if (times[mid] <= timeMs) low = mid; else high = mid;
            }
            Sample a = samples[low], b = samples[low + 1];
            double span = times[low + 1] - times[low];
            double u = Math.max(0, Math.min(1, (timeMs - times[low]) / span));
            double distance = Math.sqrt(sq(a.x() - b.x()) + sq(a.y() - b.y()) + sq(a.z() - b.z()));
            // A genuine warp (large discontinuity) must not fly through terrain.
            if (distance > 8.0) return u < 1.0 ? pose(a) : pose(b);
            // Do not ease from an idle actor towards a late packet throughout
            // a long gap. Keep it at its last known position until one tick
            // before the next sample, then interpolate that final tick.
            if (span > 250.0) {
                if (timeMs < times[low + 1] - 50.0) return pose(a);
                u = (timeMs - (times[low + 1] - 50.0)) / 50.0;
                return linear(a, b, u);
            }
            double[] xyz = new double[3];
            for (int axis = 0; axis < 3; axis++) {
                double from = coord(a, axis), to = coord(b, axis);
                double h = span;
                double u2 = u * u, u3 = u2 * u;
                double v = (2*u3 - 3*u2 + 1) * from
                        + (u3 - 2*u2 + u) * h * slopes[axis][low]
                        + (-2*u3 + 3*u2) * to
                        + (u3 - u2) * h * slopes[axis][low + 1];
                // Shape preserving: never overshoot the endpoints.
                xyz[axis] = Math.max(Math.min(from, to), Math.min(Math.max(from, to), v));
            }
            float yaw = (float) (a.yaw() + Math.IEEEremainder(b.yaw() - a.yaw(), 360.0) * u);
            float pitch = (float) (a.pitch() + (b.pitch() - a.pitch()) * u);
            return new Pose(xyz[0], xyz[1], xyz[2], yaw, pitch);
        }

        private static Pose linear(Sample a, Sample b, double u) {
            return new Pose(a.x()+(b.x()-a.x())*u, a.y()+(b.y()-a.y())*u,
                    a.z()+(b.z()-a.z())*u,
                    (float)(a.yaw()+Math.IEEEremainder(b.yaw()-a.yaw(), 360.0)*u),
                    (float)(a.pitch()+(b.pitch()-a.pitch())*u));
        }
        private static Pose pose(Sample s) { return new Pose(s.x(), s.y(), s.z(), s.yaw(), s.pitch()); }
        private static double sq(double d) { return d*d; }
        private static double coord(Sample s, int axis) {
            return axis == 0 ? s.x() : axis == 1 ? s.y() : s.z();
        }
        private static void computeSlopes(double[] val, double[] times, double[] out) {
            int n = val.length;
            if (n < 2) return;
            double[] secants = new double[n - 1];
            for (int i = 0; i < n - 1; i++) secants[i] = (val[i + 1] - val[i]) / (times[i + 1] - times[i]);
            if (n == 2) { out[0] = out[1] = secants[0]; return; }
            out[0] = endpoint(times[1] - times[0], times[2] - times[1], secants[0], secants[1]);
            out[n-1] = endpoint(times[n-1]-times[n-2], times[n-2]-times[n-3], secants[n-2], secants[n-3]);
            for (int i = 1; i < n - 1; i++) {
                double before = secants[i - 1], after = secants[i];
                if (before * after <= 0) { out[i] = 0; continue; }
                double h0 = times[i] - times[i - 1], h1 = times[i + 1] - times[i];
                double w0 = 2*h1+h0, w1 = h1+2*h0;
                out[i] = (w0+w1)/(w0/before+w1/after);
            }
        }
        private static double endpoint(double h0, double h1, double s0, double s1) {
            double slope = ((2*h0+h1)*s0-h0*s1)/(h0+h1);
            if (Math.signum(slope) != Math.signum(s0)) return 0;
            if (Math.signum(s0) != Math.signum(s1) && Math.abs(slope) > 3*Math.abs(s0)) return 3*s0;
            return slope;
        }
    }
}
