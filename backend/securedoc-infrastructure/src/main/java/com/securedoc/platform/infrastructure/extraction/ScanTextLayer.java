package com.securedoc.platform.infrastructure.extraction;

import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.apache.pdfbox.util.Matrix;
import org.apache.pdfbox.util.Vector;

import java.awt.geom.Point2D;
import java.io.IOException;

/**
 * Task 0209 (design chat 4 Dec 14:57): a scan that carries its own searchable layer. Scanners and OCR tools (ocrmypdf
 * and the like) draw the page's picture and write the text they read over it invisibly (text render mode 3). That text
 * is the sender's reading, often worse than ours (v6d layered: "seciat seclicity number" for "Social Security number"),
 * so such a page is read by our own OCR, as a page without text. A page with any visible text, or without a picture
 * over at least half of it, is not one. In memory only; nothing is kept or logged.
 */
final class ScanTextLayer {

    /** The picture covers at least this share of the page. */
    static final double PICTURE_SHARE = 0.5;

    private ScanTextLayer() {
    }

    /** Every glyph of the page drawn invisibly, over a picture covering at least half of it. A read failure: false. */
    static boolean onlyInvisibleOverPicture(PDPage page) {
        try {
            Survey survey = new Survey(page);
            survey.processPage(page);
            PDRectangle box = page.getCropBox();
            double area = (double) box.getWidth() * box.getHeight();
            return survey.invisible > 0 && survey.visible == 0 && area > 0
                    && survey.largestPicture >= PICTURE_SHARE * area;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Counts the page's glyphs by whether they are drawn, and finds its largest picture (in page units). */
    private static final class Survey extends PDFGraphicsStreamEngine {
        private int visible;
        private int invisible;
        private double largestPicture;
        private final Point2D.Float current = new Point2D.Float();

        Survey(PDPage page) {
            super(page);
        }

        @Override
        protected void showGlyph(Matrix textRenderingMatrix, PDFont font, int code, Vector displacement)
                throws IOException {
            if (getGraphicsState().getTextState().getRenderingMode() == RenderingMode.NEITHER) invisible++;
            else visible++;
        }

        @Override
        public void drawImage(PDImage image) {
            Matrix m = getGraphicsState().getCurrentTransformationMatrix();
            largestPicture = Math.max(largestPicture, Math.abs((double) m.getScalingFactorX() * m.getScalingFactorY()));
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
        }

        @Override
        public void clip(int windingRule) {
        }

        @Override
        public void moveTo(float x, float y) {
            current.setLocation(x, y);
        }

        @Override
        public void lineTo(float x, float y) {
            current.setLocation(x, y);
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            current.setLocation(x3, y3);
        }

        @Override
        public Point2D getCurrentPoint() {
            return current;
        }

        @Override
        public void closePath() {
        }

        @Override
        public void endPath() {
        }

        @Override
        public void strokePath() {
        }

        @Override
        public void fillPath(int windingRule) {
        }

        @Override
        public void fillAndStrokePath(int windingRule) {
        }

        @Override
        public void shadingFill(COSName shadingName) {
        }
    }
}
