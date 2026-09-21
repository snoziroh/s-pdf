package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Placeholder boxes read from a PDF exactly the way workflow-module's
 * {@code PdfPreviewAnalyzer} reads them: position-sorted text per page, token
 * {@code {{code}}}, box = union of the token's glyph boxes, numbered per code
 * in reading order. Coordinates are in points, origin top-left of the crop box.
 */
final class PlaceholderBoxes {

    static final Pattern TOKEN = Pattern.compile("\\{\\{([A-Za-z_][A-Za-z0-9_.-]{0,127})}}");

    private PlaceholderBoxes() {
    }

    record Box(String code, int occurrence, int page, double x, double y, double width, double height,
               double pageWidth, double pageHeight) {

        String key() {
            return code + "#" + occurrence;
        }
    }

    static List<Box> read(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            Collector collector = new Collector();
            collector.setSortByPosition(true);
            collector.getText(document);

            Map<String, Integer> occurrences = new HashMap<>();
            List<Box> boxes = new ArrayList<>();

            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                PageText text = collector.pages.get(page);

                if (text == null) {
                    continue;
                }

                PDRectangle crop = document.getPage(page - 1).getCropBox();
                Matcher matcher = TOKEN.matcher(text.text);

                while (matcher.find()) {
                    float left = Float.MAX_VALUE;
                    float right = -Float.MAX_VALUE;
                    float top = Float.MAX_VALUE;
                    float bottom = -Float.MAX_VALUE;

                    for (int index = matcher.start(); index < matcher.end(); index++) {
                        TextPosition position = text.positions.get(index);
                        left = Math.min(left, position.getXDirAdj());
                        right = Math.max(right, position.getXDirAdj() + position.getWidthDirAdj());
                        top = Math.min(top, position.getYDirAdj() - position.getHeightDir());
                        bottom = Math.max(bottom, position.getYDirAdj());
                    }

                    String code = matcher.group(1);
                    int occurrence = occurrences.merge(code, 1, Integer::sum) - 1;
                    boxes.add(new Box(code, occurrence, page, left, top, right - left, bottom - top,
                            crop.getWidth(), crop.getHeight()));
                }
            }

            return boxes;
        }
    }

    /** Boxes by {@link Box#key()}, in reading order. */
    static Map<String, Box> byKey(List<Box> boxes) {
        Map<String, Box> keyed = new LinkedHashMap<>();
        boxes.forEach(box -> keyed.put(box.key(), box));
        return keyed;
    }

    private static final class Collector extends PDFTextStripper {

        private final Map<Integer, PageText> pages = new HashMap<>();

        Collector() throws IOException {
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) throws IOException {
            PageText page = pages.computeIfAbsent(getCurrentPageNo(), ignored -> new PageText());

            for (TextPosition position : positions) {
                String unicode = position.getUnicode();

                if (unicode == null || unicode.isEmpty()) {
                    continue;
                }

                page.text.append(unicode);

                for (int index = 0; index < unicode.length(); index++) {
                    page.positions.add(position);
                }
            }

            super.writeString(text, positions);
        }
    }

    private static final class PageText {
        private final StringBuilder text = new StringBuilder();
        private final List<TextPosition> positions = new ArrayList<>();
    }
}
