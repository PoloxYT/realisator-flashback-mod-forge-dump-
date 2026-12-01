package dev.replayforge.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.replayforge.ReplayForge;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Touches ReplayForge (la plupart ne sont actives que pendant la lecture d'un replay). */
@Mod.EventBusSubscriber(modid = ReplayForge.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class Keys {
    private static final String CAT = "key.categories.realisator";

    public static final KeyMapping PLAY = new KeyMapping("key.realisator.play", InputConstants.KEY_V, CAT);
    public static final KeyMapping BACK = new KeyMapping("key.realisator.back", InputConstants.KEY_LBRACKET, CAT);
    public static final KeyMapping FWD = new KeyMapping("key.realisator.fwd", InputConstants.KEY_RBRACKET, CAT);
    public static final KeyMapping SLOWER = new KeyMapping("key.realisator.slower", InputConstants.KEY_COMMA, CAT);
    public static final KeyMapping FASTER = new KeyMapping("key.realisator.faster", InputConstants.KEY_PERIOD, CAT);
    public static final KeyMapping KEYFRAME = new KeyMapping("key.realisator.keyframe", InputConstants.KEY_K, CAT);
    public static final KeyMapping DELETE = new KeyMapping("key.realisator.delete", InputConstants.KEY_DELETE, CAT);
    public static final KeyMapping INTERP = new KeyMapping("key.realisator.interp", InputConstants.KEY_N, CAT);
    public static final KeyMapping PREVIEW = new KeyMapping("key.realisator.preview", InputConstants.KEY_P, CAT);
    public static final KeyMapping IN = new KeyMapping("key.realisator.in", InputConstants.KEY_I, CAT);
    public static final KeyMapping OUT = new KeyMapping("key.realisator.out", InputConstants.KEY_O, CAT);
    public static final KeyMapping EXPORT = new KeyMapping("key.realisator.export", InputConstants.KEY_X, CAT);
    public static final KeyMapping MARK = new KeyMapping("key.realisator.mark", InputConstants.KEY_M, CAT);
    public static final KeyMapping EDITOR = new KeyMapping("key.realisator.editor", InputConstants.KEY_G, CAT);
    public static final KeyMapping PREV_MARKER = new KeyMapping("key.realisator.prev_marker", InputConstants.KEY_PAGEUP, CAT);
    public static final KeyMapping NEXT_MARKER = new KeyMapping("key.realisator.next_marker", InputConstants.KEY_PAGEDOWN, CAT);

    private Keys() {}

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent e) {
        for (KeyMapping k : new KeyMapping[]{PLAY, BACK, FWD, SLOWER, FASTER, KEYFRAME, DELETE, INTERP, PREVIEW,
                IN, OUT, EXPORT, MARK, EDITOR, PREV_MARKER, NEXT_MARKER}) {
            e.register(k);
        }
    }

    @SubscribeEvent
    public static void overlays(RegisterGuiOverlaysEvent e) {
        e.registerAboveAll("timeline", Hud::render);
    }
}
