package dev.replayforge.export;

import dev.replayforge.client.ReplayConfig;

/** Réglages de l'export courant, initialisés depuis la config puis modifiables dans l'écran d'export. */
public final class ExportSettings {
    public static final int[][] RESOLUTIONS = {{1280, 720}, {1920, 1080}, {2560, 1440}, {3840, 2160}};
    public static final int[] FPS = {24, 30, 60, 120};
    public static final int[] SSAA = {1, 2, 4};

    private static ExportSettings current;

    public ExportFormat format = ExportFormat.MP4_H264;
    public int width, height, fps, crf;
    public int ssaa = 1;
    /** 0: proven 0.5.4.12 preview, 1: render into ORIGINAL Minecraft main target. */
    public int captureQuality = 1;
    /** 0: exact original 0.5.4.16 codec path; 1: HD color/slow H.264;
     * 2: H.264 High 4:4:4 master (software x264; not all players support it).
     * This is *encoding only* and never changes the Minecraft renderer. */
    public int encodingDetail = 1;
    /** Render-only temporal smoothing of recorded entity motion: 0 off, 1 light,
     * 2 strong, 3 maximum. This does not alter packet playback or world ticks. */
    public int entitySmoothing = 3;
    /**
     * 0 = preview/vanilla entity interpolation (default). The preview is smooth
     * because it keeps Minecraft's own interpolation and animation state.
     * 1 = experimental reconstructed trajectories from recorded packet positions.
     * Never combine the two, otherwise movement is interpolated twice.
     */
    public int entityMotionMode = 0;
    public boolean useRecordedEntityMotion() { return entityMotionMode == 1; }
    /** Débit cible (ex. 20m) ; ignoré si maxBitrate est coché, auquel cas on utilise crf. */
    public String bitrate = "20m";
    public boolean maxBitrate = true;

    public static ExportSettings current() {
        if (current == null) {
            current = new ExportSettings();
            current.width = ReplayConfig.WIDTH.get() & ~1;
            current.height = ReplayConfig.HEIGHT.get() & ~1;
            current.fps = ReplayConfig.FPS.get();
            // A modest quality improvement over the original CRF 18, without
            // overriding edits the user makes in the export UI afterward.
            current.crf = Math.min(ReplayConfig.CRF.get(), 16);
        }
        return current;
    }

    /** Facteur de supersampling réellement appliqué : on reste sous 8192 pixels de côté. */
    public int effectiveSsaa() {
        int s = ssaa;
        while (s > 1 && (width * s > 8192 || height * s > 8192)) s /= 2;
        return s;
    }

    public int renderWidth() { return width * effectiveSsaa(); }
    public int renderHeight() { return height * effectiveSsaa(); }
}
