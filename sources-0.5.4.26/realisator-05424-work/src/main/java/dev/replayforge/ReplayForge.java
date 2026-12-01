package dev.replayforge;

import com.mojang.logging.LogUtils;
import dev.replayforge.client.ReplayConfig;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

/** Mod principal. Tout le code utile est côté client. */
@Mod(ReplayForge.MOD_ID)
public class ReplayForge {
    public static final String MOD_ID = "realisator";
    public static final Logger LOGGER = LogUtils.getLogger();

    public ReplayForge() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, ReplayConfig.SPEC);
    }
}
