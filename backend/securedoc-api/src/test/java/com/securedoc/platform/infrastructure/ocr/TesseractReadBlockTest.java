package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.OcrPort;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** A block reading reads a small image of level text as it lies, as one block. A drawn line; made-up words. */
class TesseractReadBlockTest {

    @Test
    void aLevelLineIsReadAsOneBlock() throws Exception {
        BufferedImage image = new BufferedImage(900, 120, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 900, 120);
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 44));
        g.drawString("PAYMENT 4402 9177 RECEIVED", 30, 78);
        g.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        OcrPort.OcrPageOutput read = new TesseractOcrAdapter(new TesseractOcrProperties())
                .readBlock(new OcrPort.OcrPageInput(1, png.toByteArray(), "image/png", 900, 120));
        assertTrue(read.text().contains("4402") && read.text().contains("RECEIVED"), read.text());
        assertTrue(read.spans().stream().allMatch(s -> s.left() >= 0 && s.left() < 1), "places are shares of the image");
    }
}
