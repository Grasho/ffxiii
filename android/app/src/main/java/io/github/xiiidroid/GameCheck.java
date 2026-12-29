package io.github.xiiidroid;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/** Checks the game folder. Plain Java, so it is tested on the PC (tests/test_game_check.py). */
final class GameCheck {
    static final int TITLE_ID = 0x535107E4;
    static final int MEDIA_ID = 0x602A3E5A;
    private static final int EXECUTION_INFO = 0x40006;
    private static final int DISCS = 3;

    private GameCheck() {}

    /** Null when the folder is usable, else a message for the player. */
    static String problem(File game) {
        File xex = new File(game, "default.xex");
        if (!xex.isFile()) return "The game files are missing. Add your three discs again.";
        int[] ids;
        try {
            ids = readIds(xex);
        } catch (IOException e) {
            return "The game files are damaged (default.xex: " + e.getMessage() + "). Add your three discs again.";
        }
        if (ids[0] != TITLE_ID || ids[1] != MEDIA_ID) {
            return String.format("These game files are from another release (title ID %08X, media ID %08X). "
                + "Only discs with title ID %08X and media ID %08X (disc 1) work.", ids[0], ids[1], TITLE_ID, MEDIA_ID);
        }
        if (isEmpty(new File(game, "white_data"))) return "Some game files are missing (white_data). Add your three discs again.";
        for (int disc = 1; disc <= DISCS; ++disc) {
            if (isEmpty(new File(game, "_discs/" + disc))) return "Some game files are missing (_discs/" + disc + "). Add your three discs again.";
        }
        return null;
    }

    private static boolean isEmpty(File directory) {
        String[] names = directory.list();
        return names == null || names.length == 0;
    }

    /** {title ID, media ID} from the XEX2 execution info header. */
    static int[] readIds(File xex) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(xex, "r")) {
            long length = file.length();
            if (length < 24 || file.readInt() != 0x58455832) throw new IOException("not an XEX2 file");
            file.seek(20);
            int count = file.readInt();
            if (count < 0 || count > 4096 || 24 + 8L * count > length) throw new IOException("damaged header");
            for (int i = 0; i < count; ++i) {
                file.seek(24 + 8L * i);
                int key = file.readInt();
                long offset = file.readInt() & 0xFFFFFFFFL;
                if (key != EXECUTION_INFO) continue;
                if (offset + 16 > length) break;
                file.seek(offset);
                int media = file.readInt();
                file.seek(offset + 12);
                return new int[] { file.readInt(), media };
            }
            throw new IOException("no title information");
        }
    }
}
