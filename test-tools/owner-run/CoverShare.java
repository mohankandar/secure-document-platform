import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Test tool for score-folder.mjs (the owner's exported files). For each box (left,top,width,height as shares of the
 * page) the share of its pixels that are black (a redaction cover) on one page picture. Prints one share per line.
 * Run: java CoverShare.java page.png 0.1,0.2,0.05,0.01 [more boxes]
 */
public class CoverShare {
    public static void main(String[] args) throws Exception {
        BufferedImage image = ImageIO.read(new File(args[0]));
        for (int i = 1; i < args.length; i++) {
            String[] p = args[i].split(",");
            int x0 = clamp((int) Math.floor(Double.parseDouble(p[0]) * image.getWidth()), image.getWidth());
            int y0 = clamp((int) Math.floor(Double.parseDouble(p[1]) * image.getHeight()), image.getHeight());
            int x1 = clamp((int) Math.ceil((Double.parseDouble(p[0]) + Double.parseDouble(p[2])) * image.getWidth()), image.getWidth());
            int y1 = clamp((int) Math.ceil((Double.parseDouble(p[1]) + Double.parseDouble(p[3])) * image.getHeight()), image.getHeight());
            long all = 0, black = 0;
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    int rgb = image.getRGB(x, y);
                    all++;
                    if (((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255) < 120) black++;
                }
            }
            System.out.println(all == 0 ? "0" : String.valueOf((double) black / all));
        }
    }

    private static int clamp(int v, int max) {
        return Math.max(0, Math.min(max, v));
    }
}
