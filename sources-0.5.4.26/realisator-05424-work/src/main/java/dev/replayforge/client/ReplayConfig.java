package dev.replayforge.client;

import net.minecraftforge.common.ForgeConfigSpec;

public final class ReplayConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue AUTO_RECORD;
    public static final ForgeConfigSpec.BooleanValue AUTO_SAVE;
    public static final ForgeConfigSpec.ConfigValue<String> FFMPEG;
    public static final ForgeConfigSpec.IntValue FPS;
    public static final ForgeConfigSpec.IntValue WIDTH;
    public static final ForgeConfigSpec.IntValue HEIGHT;
    public static final ForgeConfigSpec.IntValue CRF;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.push("recording");
        AUTO_RECORD = b.comment("Start recording automatically when joining a world or server")
                .define("autoRecord", true);
        AUTO_SAVE = b.comment("Save the replay automatically when leaving the world")
                .define("autoSave", true);
        b.pop();
        b.push("export");
        FFMPEG = b.comment("Path to the ffmpeg executable (or just 'ffmpeg' if it is in the PATH)")
                .define("ffmpegPath", "ffmpeg");
        FPS = b.defineInRange("fps", 60, 1, 240);
        WIDTH = b.defineInRange("width", 1920, 16, 8192);
        HEIGHT = b.defineInRange("height", 1080, 16, 8192);
        CRF = b.comment("x264 quality, lower = better (18 is visually lossless)")
                .defineInRange("crf", 18, 0, 51);
        b.pop();
        SPEC = b.build();
    }

    private ReplayConfig() {}
}
