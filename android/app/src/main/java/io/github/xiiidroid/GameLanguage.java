package io.github.xiiidroid;

import android.content.Context;

/**
 * The language of the game's texts. The supported discs hold all of these; the game asks the console
 * which one to show. The voices are English on these discs.
 */
enum GameLanguage {
    ENGLISH(1, "English"),
    FRENCH(4, "Fran\u00e7ais"),
    GERMAN(3, "Deutsch"),
    ITALIAN(6, "Italiano"),
    SPANISH(5, "Espa\u00f1ol");

    private static final String KEY = "game_language";

    /** The console's number for it: the runtime's user_language. */
    final int id;
    /** In the language itself, so that it is found whatever the app's language is. */
    final String label;

    GameLanguage(int id, String label) {
        this.id = id;
        this.label = label;
    }

    /** English unless the player chose another one in the options. */
    static GameLanguage selected(Context context) {
        int id = StartPicture.preferences(context).getInt(KEY, ENGLISH.id);
        for (GameLanguage language : values()) if (language.id == id) return language;
        return ENGLISH;
    }

    static void select(Context context, GameLanguage language) {
        StartPicture.preferences(context).edit().putInt(KEY, language.id).apply();
    }
}
