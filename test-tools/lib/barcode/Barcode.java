import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.NotFoundException;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.ResultPoint;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.GenericMultipleBarcodeReader;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.pdf417.PDF417Writer;
import com.google.zxing.pdf417.PDF417Reader;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * B17 test tool (design chat 13 Dec 19:41): an ID's barcode as a key value. ZXing core 3.5.3 (already the product's
 * dependency) on the class path, run as a single file:
 * <pre>
 *   java -cp core-3.5.3.jar Barcode.java encode text.txt out.png WIDTH HEIGHT   draws a PDF417 of the file's text
 *   java -cp core-3.5.3.jar Barcode.java decode page.png [page.png ...]           every PDF417 and Code 128 on each page
 * </pre>
 * decode prints one JSON line per page: {"file", "found": [{"format", "text", "box": [x, y, w, h] as page fractions}]}.
 * A page with none prints "found": []. A barcode that no longer decodes is covered; nothing else is judged here.
 */
public class Barcode {
    public static void main(String[] args) throws Exception {
        if (args.length == 5 && args[0].equals("encode")) {
            encode(Files.readString(new File(args[1]).toPath(), StandardCharsets.UTF_8), new File(args[2]),
                    Integer.parseInt(args[3]), Integer.parseInt(args[4]));
        } else if (args.length >= 2 && args[0].equals("decode")) {
            for (int i = 1; i < args.length; i++) System.out.println(decode(new File(args[i])));
        } else {
            System.err.println("usage: Barcode encode text.txt out.png WIDTH HEIGHT | Barcode decode page.png [...]");
            System.exit(2);
        }
    }

    static void encode(String text, File out, int width, int height) throws Exception {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.MARGIN, 2);
        hints.put(EncodeHintType.ERROR_CORRECTION, 3);
        BitMatrix m = new PDF417Writer().encode(text, BarcodeFormat.PDF_417, width, height, hints);
        BufferedImage im = new BufferedImage(m.getWidth(), m.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < m.getHeight(); y++)
            for (int x = 0; x < m.getWidth(); x++) im.getRaster().setSample(x, y, 0, m.get(x, y) ? 0 : 255);
        ImageIO.write(im, "png", out);
    }

    static String decode(File png) throws Exception {
        BufferedImage im = ImageIO.read(png);
        int w = im.getWidth(), h = im.getHeight();
        // A scan's blur and a PDF's compression can hide a barcode from one way of reading that another still finds: the
        // page as it is, then twice its size, each with both of ZXing's binarizers. Any way that decodes it counts, so a
        // barcode still in a delivered copy is never taken as covered because one way missed it.
        List<Result> results = new ArrayList<>();
        for (int scale : new int[] {1, 2}) {
            BufferedImage at = scale == 1 ? im : scaled(im, scale);
            int sw = at.getWidth(), sh = at.getHeight();
            int[] px = at.getRGB(0, 0, sw, sh, null, 0, sw);
            RGBLuminanceSource source = new RGBLuminanceSource(sw, sh, px);
            for (BinaryBitmap bitmap : List.of(new BinaryBitmap(new HybridBinarizer(source)),
                    new BinaryBitmap(new com.google.zxing.common.GlobalHistogramBinarizer(source)))) {
                for (Result r : read(bitmap)) {
                    if (results.stream().noneMatch(x -> x.getText().equals(r.getText()))) results.add(scale == 1 ? r : unscaled(r, scale));
                }
            }
        }
        return json(png, results, w, h);
    }

    static BufferedImage scaled(BufferedImage im, int k) {
        BufferedImage out = new BufferedImage(im.getWidth() * k, im.getHeight() * k, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(im, 0, 0, out.getWidth(), out.getHeight(), null);
        g.dispose();
        return out;
    }

    static Result unscaled(Result r, int k) {
        ResultPoint[] pts = r.getResultPoints() == null ? null : java.util.Arrays.stream(r.getResultPoints())
                .map(p -> p == null ? null : new ResultPoint(p.getX() / k, p.getY() / k)).toArray(ResultPoint[]::new);
        return new Result(r.getText(), r.getRawBytes(), pts, r.getBarcodeFormat());
    }

    static List<Result> read(BinaryBitmap bitmap) {
        List<Result> results = new ArrayList<>();
        // PDF417 first with its own multiple reader (it finds several on a page), then Code 128 and the rest.
        try {
            for (Result r : new PDF417Reader().decodeMultiple(bitmap, Map.of(DecodeHintType.TRY_HARDER, Boolean.TRUE))) results.add(r);
        } catch (NotFoundException ignored) {
            // none
        }
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, List.of(BarcodeFormat.CODE_128));
        try {
            for (Result r : new GenericMultipleBarcodeReader(new MultiFormatReader()).decodeMultiple(bitmap, hints)) results.add(r);
        } catch (NotFoundException ignored) {
            // none
        }
        return results;
    }

    static String json(File png, List<Result> results, int w, int h) {
        StringBuilder out = new StringBuilder("{\"file\":").append(json(png.getName())).append(",\"found\":[");
        for (int i = 0; i < results.size(); i++) {
            Result r = results.get(i);
            float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -1, y1 = -1;
            for (ResultPoint p : r.getResultPoints() == null ? new ResultPoint[0] : r.getResultPoints()) {
                if (p == null) continue;
                x0 = Math.min(x0, p.getX()); y0 = Math.min(y0, p.getY());
                x1 = Math.max(x1, p.getX()); y1 = Math.max(y1, p.getY());
            }
            if (i > 0) out.append(',');
            out.append("{\"format\":").append(json(r.getBarcodeFormat().name())).append(",\"text\":").append(json(r.getText()));
            if (x1 >= 0) {
                out.append(String.format(java.util.Locale.ROOT, ",\"box\":[%.4f,%.4f,%.4f,%.4f]", x0 / w, y0 / h,
                        Math.max(x1 - x0, 1) / w, Math.max(y1 - y0, 1) / h));
            }
            out.append('}');
        }
        return out.append("]}").toString();
    }

    static String json(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }
}
