package io.github.xiiidroid;

import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Reads map pieces from a game folder on the developer's PC and saves them as pictures:
 *   javac -d OUT GameFiles.java MapPieces.java MapPiecesTest.java
 *   java -cp OUT io.github.xiiidroid.MapPiecesTest GAME FOLDER zone:name ...
 */
final class MapPiecesTest {
    public static void main(String[] args) throws Exception {
        MapPieces pieces = new MapPieces(new GameFiles(new File(args[0])));
        for (int i = 2; i < args.length; ++i) {
            String[] part = args[i].split(":");
            long start = System.nanoTime();
            GameFiles.Picture picture = pieces.read(Integer.parseInt(part[0]), part[1]);
            System.out.println(args[i] + " " + picture.width() + " " + (System.nanoTime() - start) / 1000000 + " ms");
            BufferedImage image = new BufferedImage(picture.width(), picture.height(), BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, picture.width(), picture.height(), picture.argb(), 0, picture.width());
            ImageIO.write(image, "png", new File(args[1], part[0] + "_" + part[1] + ".png"));
        }
    }
}
