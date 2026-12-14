package com.securedoc.platform.infrastructure.extraction;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.Result;
import com.google.zxing.ResultPoint;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.GenericMultipleBarcodeReader;
import com.google.zxing.pdf417.detector.Detector;
import com.google.zxing.pdf417.detector.PDF417DetectorResult;
import com.securedoc.platform.application.port.out.IdBarcodePort.Region;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Task 0375: the two-dimensional barcodes on a page image, as regions. A PDF417 (the barcode on the back of a driving
 * licence) is placed by ZXing's PDF417 detector, from its start and stop patterns, without decoding: so a code that no
 * longer decodes (scanned, faded, partly covered) is still placed whole (the 0375 proof of concept: 4 of 4 placed at
 * every resolution tried, where decoding lost one). QR, Data Matrix and Aztec codes are placed by decoding them. The
 * decoded text is never looked at.
 */
final class IdBarcodeRegions {

    /** The quiet zone around a symbol, as a share of the symbol's height (PDF417) or size (the square codes). */
    static final double PDF417_MARGIN = 0.15;
    static final double SQUARE_MARGIN = 0.25;
    /** The least margin, as a share of the page's side. */
    static final double LEAST_MARGIN = 0.005;
    /**
     * A PDF417 found only in part (one edge pattern) smaller than this, as a share of the page's width and height, is the
     * detector's noise, not a barcode: on ts1w and fs1w (no PDF417 at all) it found 6 such, each about 0.012 by 0.005 of
     * the page, on statement pages. A licence's PDF417, even on a copy reduced to a third, is wider than 0.1.
     */
    static final double PART_MIN_WIDTH = 0.05;
    static final double PART_MIN_HEIGHT = 0.01;

    private IdBarcodeRegions() {
    }

    static List<Region> find(BufferedImage image) {
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));
        List<Region> found = new ArrayList<>(pdf417(bitmap, image.getWidth(), image.getHeight()));
        found.addAll(squareCodes(bitmap, image.getWidth(), image.getHeight()));
        return found;
    }

    private static List<Region> pdf417(BinaryBitmap bitmap, int width, int height) {
        List<Region> found = new ArrayList<>();
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        PDF417DetectorResult result;
        try {
            result = Detector.detect(bitmap, hints, true);
        } catch (NotFoundException none) {
            return found;
        }
        for (ResultPoint[] points : result.getPoints()) {
            // The detector's corners: 0 and 1 the start pattern's top and bottom, 2 and 3 the stop pattern's.
            boolean whole = points.length >= 4 && points[0] != null && points[1] != null && points[2] != null
                    && points[3] != null;
            Region region = box(points, width, height, PDF417_MARGIN, "PDF_417", whole, false);
            if (region != null && !noise(region)) found.add(region);
        }
        return found;
    }

    private static List<Region> squareCodes(BinaryBitmap bitmap, int width, int height) {
        List<Region> found = new ArrayList<>();
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.POSSIBLE_FORMATS,
                List.of(BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC));
        MultiFormatReader reader = new MultiFormatReader();
        reader.setHints(hints);
        Result[] results;
        try {
            results = new GenericMultipleBarcodeReader(reader).decodeMultiple(bitmap, hints);
        } catch (NotFoundException none) {
            return found;
        }
        for (Result result : results) {
            if (result == null || result.getResultPoints() == null) continue;
            Region region = box(result.getResultPoints(), width, height, SQUARE_MARGIN,
                    result.getBarcodeFormat().name(), true, true);
            if (region != null) found.add(region);
        }
        return found;
    }

    /** A region placed only in part and too small for any ID's barcode (its quiet zone included). */
    static boolean noise(Region region) {
        return !region.whole() && (region.width() < PART_MIN_WIDTH || region.height() < PART_MIN_HEIGHT);
    }

    /**
     * The points' box with its quiet zone, in page fractions. A box that reaches past the page's edges by more than its
     * margin was not placed on this page: the region is kept but not whole. Null when there are fewer than 2 points.
     */
    static Region box(ResultPoint[] points, int width, int height, double marginShare, String format, boolean whole,
                      boolean square) {
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        int n = 0;
        for (ResultPoint p : points) {
            if (p == null) continue;
            n++;
            x0 = Math.min(x0, p.getX());
            y0 = Math.min(y0, p.getY());
            x1 = Math.max(x1, p.getX());
            y1 = Math.max(y1, p.getY());
        }
        if (n < 2) return null;
        double side = square ? Math.max(x1 - x0, y1 - y0) : y1 - y0;
        double padX = Math.max(side * marginShare, LEAST_MARGIN * width);
        double padY = Math.max(side * marginShare, LEAST_MARGIN * height);
        double left = x0 - padX, top = y0 - padY, right = x1 + padX, bottom = y1 + padY;
        boolean onPage = x0 >= 0 && y0 >= 0 && x1 <= width && y1 <= height;
        left = Math.max(0, left);
        top = Math.max(0, top);
        right = Math.min(width, right);
        bottom = Math.min(height, bottom);
        if (right <= left || bottom <= top) return null;
        return new Region(format, whole && onPage, left / width, top / height, (right - left) / width,
                (bottom - top) / height);
    }
}
