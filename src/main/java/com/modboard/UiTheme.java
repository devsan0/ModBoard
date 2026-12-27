package com.modboard;

/**
 * Colour palette of the mod menu. All colours are ARGB values.
 */
public final class UiTheme {
    private UiTheme() {}

    // Text
    public static final int TEXT_PRIMARY = 0xFFF8FAFC;
    public static final int TEXT_SECONDARY = 0xFFB4C0D4;
    public static final int TEXT_MUTED = 0xFF8391A9;
    public static final int TEXT_DIM = 0xFF6B7890;

    // Accent gradient ends (cyan -> indigo)
    public static final int ACCENT_A = 0xFF38BDF8;
    public static final int ACCENT_B = 0xFF818CF8;
    public static final int PRIMARY_TOP = 0xFF3B82F6;
    public static final int PRIMARY_BOTTOM = 0xFF6366F1;
    public static final int PRIMARY_TOP_HOVER = 0xFF60A5FA;
    public static final int PRIMARY_BOTTOM_HOVER = 0xFF818CF8;

    // Surfaces
    public static final int CARD_TOP = 0xF2151C2D;
    public static final int CARD_BOTTOM = 0xF2101523;
    public static final int CARD_TOP_HOVER = 0xF21D283E;
    public static final int CARD_BOTTOM_HOVER = 0xF2161F33;
    public static final int BORDER_SUBTLE = 0x26FFFFFF;
    public static final int BUTTON_TOP = 0xE61B2436;
    public static final int BUTTON_BOTTOM = 0xE6141B2B;
    public static final int BUTTON_TOP_HOVER = 0xE6253452;
    public static final int BUTTON_BOTTOM_HOVER = 0xE61C2842;
    public static final int INPUT_TOP = 0xE60E1524;
    public static final int INPUT_BOTTOM = 0xE60B111D;

    // Semantic
    public static final int ERROR = 0xFFF87171;
    public static final int INFO = 0xFF7DD3FC;
    public static final int SUCCESS = 0xFF4ADE80;

    private static final int[] CARD_ACCENTS = {
            0xFF38BDF8, // sky
            0xFF818CF8, // indigo
            0xFF34D399, // emerald
            0xFFFBBF24, // amber
            0xFFF472B6, // pink
            0xFFA78BFA, // violet
            0xFFFB7185, // rose
            0xFF2DD4BF // teal
    };

    /** Deterministically picks a pleasant accent colour for a mod id. */
    public static int accentFor(String modId) {
        int hash = modId == null ? 0 : modId.hashCode();
        // Spread bits a bit so similar ids do not always land on the same colour.
        hash ^= (hash >>> 16) * 0x45d9f3b;
        hash ^= hash >>> 16;
        return CARD_ACCENTS[Math.floorMod(hash, CARD_ACCENTS.length)];
    }
}
