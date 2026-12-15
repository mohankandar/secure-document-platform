import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * One review picture for review-folder.mjs: the original page on the left and the delivered page on the right, at the
 * same scale, with the key's values outlined and numbered on the original only. The delivered side is left as it is,
 * so the person judging sees exactly what was delivered.
 *
 * Usage: java ReviewPage.java out.png original.png delivered.png [number,kind,left,top,width,height ...]
 * where kind is "v" (a value to cover, red) or "m" (a must-not value, blue) and the place is in shares of the page.
 */
public class ReviewPage {
    static final int WIDTH = 1400, GAP = 16, HEAD = 28;

    public static void main(String[] a) throws Exception {
        BufferedImage original = ImageIO.read(new File(a[1]));
        BufferedImage delivered = ImageIO.read(new File(a[2]));
        int half = (WIDTH - GAP) / 2;
        double scale = (double) half / original.getWidth();
        int height = (int) Math.round(original.getHeight() * scale);
        BufferedImage out = new BufferedImage(WIDTH, height + HEAD, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, WIDTH, height + HEAD);
        g.setColor(Color.DARK_GRAY);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
        g.drawString("original (key values outlined)", 8, 20);
        g.drawString("delivered", half + GAP + 8, 20);
        g.drawImage(original, 0, HEAD, half, height, null);
        g.drawImage(delivered, half + GAP, HEAD, half, (int) Math.round(delivered.getHeight() * ((double) half / delivered.getWidth())), null);
        g.setStroke(new BasicStroke(2f));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        for (int i = 3; i < a.length; i++) {
            String[] p = a[i].split(",");
            Color color = "m".equals(p[1]) ? new Color(0, 90, 220) : new Color(220, 0, 0);
            int x = (int) Math.round(Double.parseDouble(p[2]) * half) - 2;
            int y = HEAD + (int) Math.round(Double.parseDouble(p[3]) * height) - 2;
            int w = (int) Math.round(Double.parseDouble(p[4]) * half) + 4;
            int h = (int) Math.round(Double.parseDouble(p[5]) * height) + 4;
            g.setColor(color);
            g.drawRect(x, y, w, h);
            String label = p[0];
            int lw = g.getFontMetrics().stringWidth(label) + 6;
            g.fillRect(x - lw, y, lw, 16);
            g.setColor(Color.WHITE);
            g.drawString(label, x - lw + 3, y + 13);
        }
        g.dispose();
        ImageIO.write(out, "png", new File(a[0]));
    }
}
