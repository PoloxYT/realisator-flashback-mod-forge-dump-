package dev.replayforge.export;

import java.util.List;

/** Formats de sortie pris en charge via ffmpeg. */
public enum ExportFormat {
    MP4_H264("MP4 (H.264)", "mp4", "libx264"),
    MP4_NVENC("MP4 (NVENC)", "mp4", "h264_nvenc"),
    MP4_AMF("MP4 (AMD AMF)", "mp4", "h264_amf"),
    MP4_QSV("MP4 (Intel QSV)", "mp4", "h264_qsv"),
    WEBM_VP9("WebM (VP9)", "webm", "libvpx-vp9"),
    GIF("GIF", "gif", "gif"),
    PNG_SEQUENCE("PNG sequence", "png", "png");

    public final String label;
    public final String extension;
    /** Nom de l'encodeur ffmpeg requis, utilisé pour masquer les formats indisponibles. */
    public final String encoder;

    ExportFormat(String label, String extension, String encoder) {
        this.label = label;
        this.extension = extension;
        this.encoder = encoder;
    }

    public boolean isSequence() { return this == PNG_SEQUENCE; }

    /** Conteneur : 0 = MP4, 1 = WebM, 2 = GIF, 3 = PNG. */
    public int container() {
        return switch (this) {
            case MP4_H264, MP4_NVENC, MP4_AMF, MP4_QSV -> 0;
            case WEBM_VP9 -> 1;
            case GIF -> 2;
            case PNG_SEQUENCE -> 3;
        };
    }

    /** Format suivant parmi ceux autorisés (compatibilité avec d'anciens écrans). */
    public ExportFormat next(java.util.Collection<ExportFormat> allowed) {
        ExportFormat[] v = values();
        for (int i = 1; i <= v.length; i++) {
            ExportFormat f = v[(ordinal() + i) % v.length];
            if (allowed.contains(f)) return f;
        }
        return this;
    }

    public static ExportFormat forEncoder(String encoder) {
        for (ExportFormat f : values()) if (f.encoder.equals(encoder)) return f;
        return MP4_H264;
    }

    /** Arguments d'encodage : débit cible si défini et « débit maximum » décoché, sinon qualité constante (crf). */
    public List<String> codecArgs(ExportSettings s) {
        String q = String.valueOf(s.crf);
        String br = bitrate(s.bitrate);
        boolean useBr = !s.maxBitrate && br != null;
        return switch (this) {
            case MP4_H264 -> h264Args(s, q, br, useBr);
            case MP4_NVENC -> useBr
                    ? List.of("-c:v", "h264_nvenc", "-preset", "p5", "-rc", "vbr", "-b:v", br, "-pix_fmt", "yuv420p", "-movflags", "+faststart")
                    : List.of("-c:v", "h264_nvenc", "-preset", "p5", "-rc", "vbr", "-cq", q, "-b:v", "0", "-pix_fmt", "yuv420p", "-movflags", "+faststart");
            case MP4_AMF -> useBr
                    ? List.of("-c:v", "h264_amf", "-quality", "quality", "-rc", "vbr_peak", "-b:v", br, "-pix_fmt", "yuv420p", "-movflags", "+faststart")
                    : List.of("-c:v", "h264_amf", "-quality", "quality", "-rc", "cqp", "-qp_i", q, "-qp_p", q, "-pix_fmt", "yuv420p", "-movflags", "+faststart");
            case MP4_QSV -> useBr
                    ? List.of("-c:v", "h264_qsv", "-b:v", br, "-pix_fmt", "nv12", "-movflags", "+faststart")
                    : List.of("-c:v", "h264_qsv", "-global_quality", q, "-pix_fmt", "nv12", "-movflags", "+faststart");
            case WEBM_VP9 -> useBr
                    ? List.of("-c:v", "libvpx-vp9", "-b:v", br, "-pix_fmt", "yuv420p")
                    : List.of("-c:v", "libvpx-vp9", "-crf", q, "-b:v", "0", "-pix_fmt", "yuv420p");
            case GIF -> List.of("-loop", "0");
            case PNG_SEQUENCE -> List.of("-c:v", "png");
        };
    }

    /** Changes H.264 compression and color fidelity, never the Minecraft render pipeline.
     * Original mode intentionally reproduces the 0.5.4.16 codec arguments. */
    private static List<String> h264Args(ExportSettings s, String q, String br, boolean useBr) {
        if (s.encodingDetail <= 0) {
            return useBr
                    ? List.of("-c:v", "libx264", "-preset", "fast", "-b:v", br, "-pix_fmt", "yuv420p", "-movflags", "+faststart")
                    : List.of("-c:v", "libx264", "-preset", "fast", "-crf", q, "-pix_fmt", "yuv420p", "-movflags", "+faststart");
        }
        boolean master = s.encodingDetail >= 2;
        java.util.ArrayList<String> args = new java.util.ArrayList<>(List.of(
                "-c:v", "libx264", "-preset", "slow", "-tune", "animation"));
        if (useBr) args.addAll(List.of("-b:v", br));
        else args.addAll(List.of("-crf", q));
        args.addAll(List.of(
                "-pix_fmt", master ? "yuv444p" : "yuv420p",
                "-profile:v", master ? "high444" : "high",
                "-color_primaries", "bt709", "-color_trc", "bt709", "-colorspace", "bt709",
                "-movflags", "+faststart"));
        return args;
    }

    /** ffmpeg lit « m » comme milli : on passe les suffixes m / g en majuscules (méga / giga). */
    private static String bitrate(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        char last = t.charAt(t.length() - 1);
        if (last == 'm' || last == 'g') t = t.substring(0, t.length() - 1) + Character.toUpperCase(last);
        return t;
    }
}
