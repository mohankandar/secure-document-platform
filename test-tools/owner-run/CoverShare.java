import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Test tool for score-folder.mjs (the owner's exported files): how much of a must-not value's ink a cover hides.
 * For each box (left,top,width,height as shares of the page), its ink is the dark pixels inside the box on the original
 * page picture. An ink pixel is hidden on a picture when every pixel of the square around it (its radius scaled with
 * the page) is black there: a cover is a solid black area, while printed ink has light paper beside it. So a cover's
 * edge that reaches only the empty margin of the box hides nothing, and a cover over one character hides that
 * character's ink. Prints one line per box: "ink hiddenOnOriginal hiddenOnCopy" (pixel counts).
 * Run: java CoverShare.java original.png copy.png 0.1,0.2,0.05,0.01 [more boxes]
 */
public class CoverShare {
    /** Darker than this (sum of R, G and B) is ink on the original page. */
    static final int INK = 384;
    /** Darker than this (sum of R, G and B) is black, as a redaction cover is. */
    static final int BLACK = 120;

    public static void main(String[] args) throws Exception {
        BufferedImage original = ImageIO.read(new File(args[0]));
        BufferedImage copy = ImageIO.read(new File(args[1]));
        int[][] before = blackSums(original);
        int[][] after = blackSums(copy);
        int rOriginal = radius(original);
        int rCopy = radius(copy);
        for (int i = 2; i < args.length; i++) {
            String[] p = args[i].split(",");
            double left = Double.parseDouble(p[0]), top = Double.parseDouble(p[1]);
            double width = Double.parseDouble(p[2]), height = Double.parseDouble(p[3]);
            int x0 = clamp((int) Math.floor(left * original.getWidth()), original.getWidth());
            int y0 = clamp((int) Math.floor(top * original.getHeight()), original.getHeight());
            int x1 = clamp((int) Math.ceil((left + width) * original.getWidth()), original.getWidth());
            int y1 = clamp((int) Math.ceil((top + height) * original.getHeight()), original.getHeight());
            long ink = 0, hiddenBefore = 0, hiddenAfter = 0;
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    if (sum(original.getRGB(x, y)) >= INK) continue;
                    ink++;
                    if (allBlack(before, x, y, rOriginal)) hiddenBefore++;
                    // The same place on the copy (its picture may be rendered at another size).
                    int cx = (int) ((x + 0.5) * copy.getWidth() / original.getWidth());
                    int cy = (int) ((y + 0.5) * copy.getHeight() / original.getHeight());
                    if (allBlack(after, cx, cy, rCopy)) hiddenAfter++;
                }
            }
            System.out.println(ink + " " + hiddenBefore + " " + hiddenAfter);
        }
    }

    /** About 3 pixels at 150 dpi on a letter page; at least 2. */
    static int radius(BufferedImage image) {
        return Math.max(2, Math.round(image.getHeight() / 550f));
    }

    static int sum(int rgb) {
        return ((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255);
    }

    /** Summed-area table of the black pixels: s[y][x] = black pixels above and left of (x, y). */
    static int[][] blackSums(BufferedImage image) {
        int w = image.getWidth(), h = image.getHeight();
        int[][] s = new int[h + 1][w + 1];
        for (int y = 0; y < h; y++) {
            int row = 0;
            for (int x = 0; x < w; x++) {
                if (sum(image.getRGB(x, y)) < BLACK) row++;
                s[y + 1][x + 1] = s[y][x + 1] + row;
            }
        }
        return s;
    }

    /** Every pixel of the square of radius r around (x, y) is black; a square that leaves the page is not. */
    static boolean allBlack(int[][] s, int x, int y, int r) {
        int h = s.length - 1, w = s[0].length - 1;
        int xa = x - r, ya = y - r, xb = x + r + 1, yb = y + r + 1;
        if (xa < 0 || ya < 0 || xb > w || yb > h) return false;
        int black = s[yb][xb] - s[ya][xb] - s[yb][xa] + s[ya][xa];
        return black == (2 * r + 1) * (2 * r + 1);
    }

    private static int clamp(int v, int max) {
        return Math.max(0, Math.min(max, v));
    }
}
