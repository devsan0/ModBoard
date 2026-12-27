package com.modboard;

import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.TranslatableEnum;

/**
 * Client settings of the mod. They are stored in {@code config/modboard-client.toml} and are
 * editable both from the mod menu's own bottom slider and from the standard NeoForge config UI.
 */
public final class ModBoardConfig {
    public static final double MIN_CARD_SCALE = 0.75D;
    public static final double MAX_CARD_SCALE = 1.5D;
    public static final double DEFAULT_CARD_SCALE = 1.0D;

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.DoubleValue CARD_SCALE = BUILDER
            .comment("Scale of the mod cards on the ModBoard screen (frame, icon and text).",
                    "Range: 0.75 - 1.5 (100% = default).")
            .defineInRange("cardScale", DEFAULT_CARD_SCALE, MIN_CARD_SCALE, MAX_CARD_SCALE);

    public static final ModConfigSpec.EnumValue<SortMode> SORT_MODE = BUILDER
            .comment("Default sorting order of the mod cards.")
            .defineEnum("sortMode", SortMode.NAME_ASC);

    public static final ModConfigSpec CLIENT_SPEC = BUILDER.build();

    private ModBoardConfig() {}

    public static double getCardScale() {
        try {
            return Mth.clamp(CARD_SCALE.get(), MIN_CARD_SCALE, MAX_CARD_SCALE);
        } catch (RuntimeException ex) {
            // The config is not loaded yet (or failed to load) - fall back to the default.
            return DEFAULT_CARD_SCALE;
        }
    }

    public static void setCardScale(double value) {
        double clamped = Mth.clamp(value, MIN_CARD_SCALE, MAX_CARD_SCALE);
        try {
            CARD_SCALE.set(clamped);
            CARD_SCALE.save();
        } catch (RuntimeException ex) {
            ModBoardMod.LOGGER.debug("Could not save card scale to the config", ex);
        }
    }

    public static SortMode getSortMode() {
        try {
            SortMode mode = SORT_MODE.get();
            return mode == null ? SortMode.NAME_ASC : mode;
        } catch (RuntimeException ex) {
            return SortMode.NAME_ASC;
        }
    }

    public static void setSortMode(SortMode mode) {
        try {
            SORT_MODE.set(mode == null ? SortMode.NAME_ASC : mode);
            SORT_MODE.save();
        } catch (RuntimeException ex) {
            ModBoardMod.LOGGER.debug("Could not save sort mode to the config", ex);
        }
    }

    public enum SortMode implements TranslatableEnum {
        NAME_ASC,
        NAME_DESC,
        CONFIG_FIRST;

        public SortMode next() {
            SortMode[] values = values();
            return values[(ordinal() + 1) % values.length];
        }

        public String translationKey() {
            return "modboard.sort." + name().toLowerCase(Locale.ROOT);
        }

        @Override
        public Component getTranslatedName() {
            return Component.translatable("modboard.configuration.sortMode." + name().toLowerCase(Locale.ROOT));
        }
    }
}
