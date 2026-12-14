package com.securedoc.platform.infrastructure.extraction;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.Result;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.GenericMultipleBarcodeReader;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Task 0379: which barcodes on an image still decode to text, by format only. The same reader as the routing markers
 * (task 0326's {@code PdfRoutingMarkerDetectionAdapter}): every format ZXing knows, PDF417 and QR included, trying
 * harder. The decoded text is looked at only to see that it is not empty; it is never returned, kept or logged.
 */
final class BarcodeFormats {

    private BarcodeFormats() {
    }

    static List<String> decoding(BufferedImage image) {
        List<String> formats = new ArrayList<>();
        try {
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));
            Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
            hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            MultiFormatReader delegate = new MultiFormatReader();
            delegate.setHints(hints);
            Result[] results = new GenericMultipleBarcodeReader(delegate).decodeMultiple(bitmap, hints);
            if (results != null) {
                for (Result result : results) {
                    if (result == null || result.getText() == null || result.getText().isBlank()) continue;
                    formats.add(result.getBarcodeFormat().name());
                }
            }
        } catch (NotFoundException nothing) {
            // Nothing decodes on this image.
        }
        return formats;
    }
}
