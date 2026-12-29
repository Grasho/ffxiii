package io.github.xiiidroid;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.FileNotFoundException;
import java.io.IOException;

/** The disc images the player chose, remembered so that a stopped setup can carry on. */
final class Discs {
    private static final String KEY = "disc_";

    private Discs() {}

    private static SharedPreferences preferences(Context context) {
        return StartPicture.preferences(context);
    }

    static Uri chosen(Context context, int number) {
        String uri = preferences(context).getString(KEY + number, null);
        return uri == null ? null : Uri.parse(uri);
    }

    static void keep(Context context, int number, Uri uri) {
        // Without this the file may only be read until the app closes.
        context.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        preferences(context).edit().putString(KEY + number, uri.toString()).apply();
    }

    static void forget(Context context, int number) {
        preferences(context).edit().remove(KEY + number).apply();
    }

    /** Lets go of all the files once they are not needed any more. */
    static void release(Context context) {
        for (int number = 1; number <= DiscImage.DISCS; ++number) forget(context, number);
        for (android.content.UriPermission held : context.getContentResolver().getPersistedUriPermissions()) {
            context.getContentResolver().releasePersistableUriPermission(held.getUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
    }

    /** An open disc image. */
    static final class Opened implements AutoCloseable {
        final DiscImage image;
        private final ParcelFileDescriptor file;

        Opened(Context context, Uri uri) throws IOException {
            try {
                file = context.getContentResolver().openFileDescriptor(uri, "r");
            } catch (RuntimeException e) {
                // The file was moved, or may not be read any more: the player has to choose it again.
                FileNotFoundException gone = new FileNotFoundException("a disc file was moved or cannot be opened");
                gone.initCause(e);
                throw gone;
            }
            if (file == null) throw new FileNotFoundException(String.valueOf(uri));
            DiscImage read = null;
            try {
                read = new DiscImage(new java.io.FileInputStream(file.getFileDescriptor()).getChannel());
            } finally {
                if (read == null) file.close();
            }
            image = read;
        }

        @Override
        public void close() throws IOException {
            file.close();
        }
    }
}
