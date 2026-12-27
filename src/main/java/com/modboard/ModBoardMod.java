package com.modboard;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import org.slf4j.Logger;

/**
 * Common entry point of the mod. Registers the client config spec; all UI code lives in
 * {@link ModBoardClient} so this class is safe to load on a dedicated server as well.
 */
@Mod(ModBoardMod.MOD_ID)
public final class ModBoardMod {
    public static final String MOD_ID = "modboard";
    public static final Logger LOGGER = LogUtils.getLogger();

    public ModBoardMod(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, ModBoardConfig.CLIENT_SPEC, "modboard-client.toml");
    }
}
