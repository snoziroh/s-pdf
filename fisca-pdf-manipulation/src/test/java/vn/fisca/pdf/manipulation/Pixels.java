package vn.fisca.pdf.manipulation;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.function.IntPredicate;

/** Bitmap helpers for the editing tests: render with PDFBox at 72 DPI (1 user unit = 1 pixel) and look at pixels. */
final class Pixels {

    private Pixels() {
    }

    static BufferedImage render(byte[] pdf, int page) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFRenderer(document).renderImageWithDPI(page, 72);
        }
    }

    static boolean isRed(int rgb) {
        return ((rgb >> 16) & 255) > 200 && ((rgb >> 8) & 255) < 60 && (rgb & 255) < 60;
    }

    static boolean isGreen(int rgb) {
        return ((rgb >> 16) & 255) < 60 && ((rgb >> 8) & 255) > 200 && (rgb & 255) < 60;
    }

    static boolean isBlue(int rgb) {
        return ((rgb >> 16) & 255) < 60 && ((rgb >> 8) & 255) < 60 && (rgb & 255) > 200;
    }

    static boolean isDark(int rgb) {
        return ((rgb >> 16) & 255) < 110 && ((rgb >> 8) & 255) < 110 && (rgb & 255) < 110;
    }

    static boolean isWhite(int rgb) {
        return ((rgb >> 16) & 255) > 245 && ((rgb >> 8) & 255) > 245 && (rgb & 255) > 245;
    }

    /** {minX, minY, maxX, maxY} of matching pixels, or null. */
    static int[] bounds(BufferedImage image, IntPredicate match) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = -1;
        int maxY = -1;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (match.test(image.getRGB(x, y))) {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        return maxX < 0 ? null : new int[]{minX, minY, maxX, maxY};
    }

    static double centerX(int[] bounds) {
        return (bounds[0] + bounds[2] + 1) / 2.0;
    }

    static double centerY(int[] bounds) {
        return (bounds[1] + bounds[3] + 1) / 2.0;
    }

    static int rgb(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) & 0xFFFFFF;
    }

    static int channel(int rgb, int shift) {
        return (rgb >> shift) & 255;
    }

    /** Pixels that differ between two equally sized images, ignoring the (inclusive) rectangle. */
    static long differencesOutside(BufferedImage a, BufferedImage b, int x0, int y0, int x1, int y1) {
        long different = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                boolean inside = x >= x0 && x <= x1 && y >= y0 && y <= y1;
                if (!inside && a.getRGB(x, y) != b.getRGB(x, y)) {
                    different++;
                }
            }
        }
        return different;
    }

    static byte[] png(int width, int height, java.util.function.BiFunction<Integer, Integer, Integer> argb) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, argb.apply(x, y));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    static byte[] jpeg(int width, int height, Color color) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", out);
        return out.toByteArray();
    }
}
