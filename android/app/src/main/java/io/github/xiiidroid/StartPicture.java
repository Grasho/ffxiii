package io.github.xiiidroid;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.widget.ImageView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** The picture behind the start screen: the app's own scene, or a copy of one the player chose. */
final class StartPicture {
    private static final int MAX_SIDE = 2400;

    private StartPicture() {}

    static File file(Context context) {
        return new File(context.getFilesDir(), "start_picture.jpg");
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("start_screen", Context.MODE_PRIVATE);
    }

    static boolean buttonsOnRight(Context context) {
        return preferences(context).getBoolean("buttons_right", false);
    }

    /** Copies the picture into the app, no larger than the screen needs. Not for the main thread. */
    static void choose(Context context, Uri uri) throws IOException {
        Bitmap bitmap;
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.getContentResolver(), uri),
                (decoder, info, source) -> {
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int side = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                    if (side > MAX_SIDE) {
                        decoder.setTargetSize(Math.max(1, info.getSize().getWidth() * MAX_SIDE / side),
                            Math.max(1, info.getSize().getHeight() * MAX_SIDE / side));
                    }
                });
        } else {
            try (InputStream input = context.getContentResolver().openInputStream(uri)) {
                bitmap = BitmapFactory.decodeStream(input);
            }
        }
        if (bitmap == null) throw new IOException("not a picture");
        File part = new File(context.getFilesDir(), "start_picture.part");
        try (OutputStream output = new FileOutputStream(part)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)) throw new IOException("cannot save");
        }
        if (!part.renameTo(file(context))) throw new IOException("cannot save");
    }

    /** Null for the app's own scene. */
    static Bitmap load(Context context) {
        File file = file(context);
        return file.isFile() ? BitmapFactory.decodeFile(file.getPath()) : null;
    }

    /** Fills the view. What must be cut from a tall picture goes from the bottom: heads are at the top. */
    static void fill(ImageView view, int width, int height) {
        if (view.getDrawable() == null || width == 0 || height == 0) return;
        float w = view.getDrawable().getIntrinsicWidth(), h = view.getDrawable().getIntrinsicHeight();
        float scale = Math.max(width / w, height / h);
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate((width - w * scale) / 2, (height - h * scale) * .06f);
        view.setScaleType(ImageView.ScaleType.MATRIX);
        view.setImageMatrix(matrix);
    }
}
