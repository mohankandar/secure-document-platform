package com.securedoc.platform.infrastructure.extraction;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.Result;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.GenericMultipleBarcodeReader;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import com.securedoc.platform.application.port.out.PageImagePort.Barcode;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Task 0379: which barcodes on an image still decode to text, with that text. The same reader as the routing markers
 * (task 0326's {@code PdfRoutingMarkerDetectionAdapter}): every format ZXing knows, PDF417 and QR included, trying
 * harder. The text is returned to the final check, which looks in it for a value of an on kind; it is never kept or
 * logged.
 *
 * <p>Task 0379 bar (B, 14 Dec 06:35, id1w-22): a licence's PDF417 on a scan-like page that the full drawing does not
 * decode can decode at half its size, where the scan's grain averages out; the scorer read it so, and the page went out
 * with it readable. So when nothing decodes, the image is read once more at half size, for PDF417 only (at that size
 * text and lines also "decode" as short 1D codes, never as PDF417). PoC on B's id1w round 20261214-111348, 52 delivered
 * pages: the 4 licence barcodes all caught (id1w-22 only at half size), no other page held.
 */
final class BarcodeFormats {

    private BarcodeFormats() {
    }

    static List<Barcode> decoding(BufferedImage image) {
        List<Barcode> formats = decoding(image, null);
        if (!formats.isEmpty()) return formats;
        BufferedImage half = half(image);
        try {
            return decoding(half, List.of(BarcodeFormat.PDF_417));
        } finally {
            half.flush();
        }
    }

    /** The barcodes that decode on {@code image}; {@code only} null for every format ZXing knows. */
    private static List<Barcode> decoding(BufferedImage image, List<BarcodeFormat> only) {
        List<Barcode> formats = new ArrayList<>();
        try {
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));
            Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
            hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            if (only != null) hints.put(DecodeHintType.POSSIBLE_FORMATS, only);
            MultiFormatReader delegate = new MultiFormatReader();
            delegate.setHints(hints);
            Result[] results = new GenericMultipleBarcodeReader(delegate).decodeMultiple(bitmap, hints);
            if (results != null) {
                for (Result result : results) {
                    if (result == null || result.getText() == null || result.getText().isBlank()) continue;
                    formats.add(new Barcode(result.getBarcodeFormat().name(), result.getText()));
                }
            }
        } catch (NotFoundException nothing) {
            // Nothing decodes on this image.
        }
        return formats;
    }

    /** The image at half its size, smoothed (bilinear), in grey. */
    private static BufferedImage half(BufferedImage image) {
        BufferedImage out = new BufferedImage(Math.max(1, image.getWidth() / 2), Math.max(1, image.getHeight() / 2),
                BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(image, 0, 0, out.getWidth(), out.getHeight(), null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
