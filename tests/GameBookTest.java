package io.github.xiiidroid;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import javax.imageio.ImageIO;

/**
 * Prints the book for the state that companion_test wrote for a snapshot, and saves pictures:
 *   javac -d OUT GameFiles.java GameBook.java GameBookTest.java
 *   java -cp OUT io.github.xiiidroid.GameBookTest GAME LANGUAGE STATE [FOLDER pair:name ...]
 */
final class GameBookTest {
    public static void main(String[] args) throws Exception {
        long start = System.nanoTime();
        GameFiles files = new GameFiles(new File(args[0]));
        GameBook book = new GameBook(files, args[1]);
        System.out.println("read in " + (System.nanoTime() - start) / 1000000 + " ms");
        String entries = null, foes = null;
        for (String line : Files.readAllLines(new File(args[2]).toPath())) {
            if (line.startsWith("book\t")) entries = line.substring(5);
            if (line.startsWith("known\t")) foes = line.substring(6);
        }
        book.open(new GameBook.Unlocked(entries, foes));
        for (GameBook.Person person : book.met) {
            System.out.println(person.key() + " = " + person.name() + ", " + person.picture() + ", profile " + (person.profile() != null) + ", story " + person.story().size());
        }
        System.out.println("not met " + book.notMet);
        for (int category = 0; category < 8; ++category) {
            StringBuilder line = new StringBuilder(category + " (" + book.entries(category).size() + ")");
            for (GameBook.Entry entry : book.entries(category)) line.append(" | ").append(entry.title()).append(' ').append(entry.pages().size()).append(' ').append(entry.picture());
            System.out.println(line);
        }
        System.out.println("chapters " + book.chapters.keySet());
        for (GameBook.Foe foe : book.foes) System.out.println(foe);
        for (int i = 4; i < args.length; ++i) {
            String[] part = args[i].split(":");
            GameFiles.Picture picture = files.picture(part[0], part[1]);
            BufferedImage image = new BufferedImage(picture.width(), picture.height(), BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, picture.width(), picture.height(), picture.argb(), 0, picture.width());
            ImageIO.write(image, "png", new File(args[3], part[1] + i + ".png"));
        }
    }
}
