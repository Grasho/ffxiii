package io.github.xiiidroid;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * How the picture is drawn. STANDARD is what was tuned and tested on the AYN Thor; the others are for
 * slower and faster devices. Plain Java, for the tests.
 */
enum GraphicsQuality {
    /** The picture the game draws, stretched by the display: nothing extra. */
    LIGHTER("720", "none", "bilinear", "-1"),
    // 1080 is enough for the Thor's screen. At 720 the display stretched the picture and FSR had nothing
    // to scale. The game draws below the screen's resolution: smooth its edges, then scale up sharply.
    // Battery: keep the game's own texture filtering (-1), not the runtime's forced 4x anisotropic.
    STANDARD("1080", "fxaa", "fsr", "-1"),
    /** Up to a 1440p screen, and 16x anisotropic: the ground stays sharp into the distance. */
    SHARPER("1440", "fxaa", "fsr", "5"),
    /** Four times the pixels. Too slow and hot on the AYN Thor. */
    DOUBLE("1440", "fxaa", "fsr", "5");

    static final String KEY = "graphics_quality";

    private final String[] values;

    GraphicsQuality(String... values) {
        this.values = values;
    }

    /** The runtime's settings, as environment variables. */
    Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("REX_PRESENT_MAX_HEIGHT", values[0]);
        settings.put("REX_SWAP_POST_EFFECT", values[1]);
        settings.put("REX_PRESENT_EFFECT", values[2]);
        settings.put("REX_ANISOTROPIC_OVERRIDE", values[3]);
        if (this == DOUBLE) settings.put("REX_RESOLUTION_SCALE", "2");
        return settings;
    }

    /** STANDARD for anything unknown, such as a choice made in a newer version. */
    static GraphicsQuality of(String name) {
        for (GraphicsQuality quality : values()) if (quality.name().equals(name)) return quality;
        return STANDARD;
    }
}
