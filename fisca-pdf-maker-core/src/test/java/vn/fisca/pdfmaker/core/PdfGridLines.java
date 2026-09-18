package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the cell grid of a rendered sheet: the x of every vertical rule and the
 * y of every horizontal one, measured from the top of the page.
 *
 * <p>Excel paints a border as a thin filled rectangle and we stroke a line, so
 * rules closer together than {@link #CLUSTER_POINTS} are merged and reported at
 * their centre. That makes the two PDFs comparable — see
 * {@code XlsxPrintGeometryE2eTest}.</p>
 *
 * <p>Run it on any PDF to see the grid:</p>
 *
 * <pre>
 * java -cp fisca-pdf-maker-core/target/test-classes;... \
 *     vn.fisca.pdfmaker.core.PdfGridLines some.pdf
 * </pre>
 */
final class PdfGridLines {

    /** Rules closer than this belong to the same border. */
    private static final double CLUSTER_POINTS = 1.2;

    /** Shorter segments are glyph decoration or noise, not a cell border. */
    private static final double MIN_LENGTH_POINTS = 4.0;

    private static final double STRAIGHT_POINTS = 0.05;

    private final List<Page> pages;

    private PdfGridLines(List<Page> pages) {
        this.pages = pages;
    }

    /** The rules of one page, sorted, in points from the left and top edges. */
    record Page(List<Double> verticals, List<Double> horizontals) {
    }

    List<Page> pages() {
        return pages;
    }

    static PdfGridLines read(byte[] pdf) throws IOException {
        List<Page> pages = new ArrayList<>();

        try (PDDocument document = Loader.loadPDF(pdf)) {
            for (PDPage page : document.getPages()) {
                Collector collector = new Collector(page);
                collector.processPage(page);
                pages.add(new Page(
                        cluster(collector.verticals),
                        cluster(collector.horizontals)
                ));
            }
        }

        return new PdfGridLines(pages);
    }

    /** Merges rules that belong to the same border and returns their centres. */
    private static List<Double> cluster(List<Double> positions) {
        List<Double> sorted = new ArrayList<>(positions);
        sorted.sort(null);

        List<Double> centres = new ArrayList<>();
        int start = 0;

        while (start < sorted.size()) {
            int end = start + 1;

            while (end < sorted.size()
                    && sorted.get(end) - sorted.get(end - 1) <= CLUSTER_POINTS) {
                end++;
            }

            centres.add((sorted.get(start) + sorted.get(end - 1)) / 2);
            start = end;
        }

        return centres;
    }

    public static void main(String[] args) throws IOException {
        PdfGridLines grid = read(Files.readAllBytes(Path.of(args[0])));

        for (int index = 0; index < grid.pages().size(); index++) {
            Page page = grid.pages().get(index);
            System.out.println("page " + (index + 1));
            System.out.println("  vertical   " + page.verticals());
            System.out.println("  horizontal " + page.horizontals());
        }
    }

    /** Collects the straight segments of a page, strokes and filled rules alike. */
    private static final class Collector extends PDFGraphicsStreamEngine {

        private final List<Point2D> path = new ArrayList<>();
        private final List<Double> verticals = new ArrayList<>();
        private final List<Double> horizontals = new ArrayList<>();
        private final float height;

        private Collector(PDPage page) {
            super(page);
            this.height = page.getCropBox().getHeight();
        }

        private void segment(Point2D from, Point2D to) {
            double dx = Math.abs(from.getX() - to.getX());
            double dy = Math.abs(from.getY() - to.getY());

            if (dx < STRAIGHT_POINTS && dy >= MIN_LENGTH_POINTS) {
                verticals.add(from.getX());
            } else if (dy < STRAIGHT_POINTS && dx >= MIN_LENGTH_POINTS) {
                horizontals.add(height - from.getY());
            }
        }

        private void flush() {
            for (int index = 0; index + 1 < path.size(); index++) {
                segment(path.get(index), path.get(index + 1));
            }

            path.clear();
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            path.add(p0);
            path.add(p1);
            path.add(p2);
            path.add(p3);
            path.add(p0);
        }

        @Override
        public void drawImage(PDImage image) {
        }

        @Override
        public void clip(int windingRule) {
            path.clear();
        }

        @Override
        public void moveTo(float x, float y) {
            flush();
            path.add(new Point2D.Float(x, y));
        }

        @Override
        public void lineTo(float x, float y) {
            path.add(new Point2D.Float(x, y));
        }

        @Override
        public Point2D getCurrentPoint() {
            return path.isEmpty() ? new Point2D.Float() : path.get(path.size() - 1);
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            path.add(new Point2D.Float(x3, y3));
        }

        @Override
        public void closePath() {
            if (!path.isEmpty()) {
                path.add(path.get(0));
            }
        }

        @Override
        public void endPath() {
            flush();
        }

        @Override
        public void strokePath() {
            flush();
        }

        @Override
        public void fillPath(int windingRule) {
            flush();
        }

        @Override
        public void fillAndStrokePath(int windingRule) {
            flush();
        }

        @Override
        public void shadingFill(COSName shadingName) {
        }
    }
}
