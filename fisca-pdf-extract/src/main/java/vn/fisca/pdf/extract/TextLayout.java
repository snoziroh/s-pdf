package vn.fisca.pdf.extract;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import vn.fisca.font.vietnamese.VietnameseLegacyFont;

/**
 * Turns positioned glyphs into lines in reading order: combining marks join their base letter, overprinted
 * duplicates (fake bold) are dropped, glyphs cluster into lines by baseline, gaps become spaces, large gaps split a
 * line into pieces, and a recursive XY cut orders columns before rows.
 */
public final class TextLayout {

    /** A gap wider than this many ems between glyphs inserts a space. */
    static final double SPACE_GAP = 0.12;
    /** A gap wider than this many ems splits a line into separate pieces (columns, table cells). */
    static final double SPLIT_GAP = 1.5;

    private TextLayout() {
    }

    /** The page's text lines in reading order. */
    public static List<TextLine> lines(PageContent page) {
        List<TextGlyph> glyphs = mergeMarks(page.glyphs());
        Map<Long, List<TextGlyph>> byAngle = new LinkedHashMap<>();
        for (TextGlyph glyph : glyphs) {
            if (glyph.text().isBlank() || glyph.fontSize() <= 0.1) {
                continue;
            }
            long bucket = glyph.horizontal() ? 0 : Math.round(Math.toDegrees(glyph.angle()) / 5) * 5;
            byAngle.computeIfAbsent(bucket, k -> new ArrayList<>()).add(glyph);
        }
        List<TextLine> horizontal = new ArrayList<>();
        List<TextLine> rotated = new ArrayList<>();
        for (Map.Entry<Long, List<TextGlyph>> group : byAngle.entrySet()) {
            double angle = group.getKey() == 0 ? 0 : Math.toRadians(group.getKey());
            List<TextLine> lines = cluster(group.getValue(), angle);
            (group.getKey() == 0 ? horizontal : rotated).addAll(lines);
        }
        List<TextLine> ordered = new ArrayList<>();
        order(horizontal, ordered);
        rotated.sort(Comparator.comparingInt(TextLine::sequence));
        ordered.addAll(rotated);
        return ordered;
    }

    /** Plain text of a page: lines in reading order, a blank line where the vertical gap suggests a new block. */
    public static String text(PageContent page) {
        List<TextLine> lines = lines(page);
        StringBuilder text = new StringBuilder();
        TextLine previous = null;
        for (TextLine line : lines) {
            if (previous != null) {
                boolean sameRow = Math.abs(line.baseline() - previous.baseline()) < previous.fontSize() * 0.5
                        && line.x() > previous.endX();
                if (sameRow) {
                    text.append("  ");
                } else {
                    text.append('\n');
                    double gap = line.top() - previous.bottom();
                    if (gap > Math.max(line.fontSize(), previous.fontSize()) * 0.9) {
                        text.append('\n');
                    }
                }
            }
            text.append(line.text());
            previous = line;
        }
        return text.toString();
    }

    // ---------------------------------------------------------------------------------------------------------------

    /** Glyphs whose text is only combining marks are appended to the preceding glyph when it is close by. */
    static List<TextGlyph> mergeMarks(List<TextGlyph> glyphs) {
        List<TextGlyph> merged = new ArrayList<>(glyphs.size());
        for (TextGlyph glyph : glyphs) {
            if (!merged.isEmpty() && isMarks(glyph.text())) {
                TextGlyph base = merged.get(merged.size() - 1);
                double size = Math.max(base.fontSize(), glyph.fontSize());
                if (Math.abs(base.y() - glyph.y()) < size && glyph.x() > base.x() - size * 0.3
                        && glyph.x() < base.endX() + size * 0.5) {
                    merged.set(merged.size() - 1, new TextGlyph(base.text() + glyph.text(), base.x(), base.y(),
                            base.width(), base.fontSize(), base.angle(), base.font(), base.rgb(), base.invisible(),
                            base.sequence()));
                    continue;
                }
            }
            merged.add(glyph);
        }
        return merged;
    }

    private static boolean isMarks(String text) {
        if (text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int type = Character.getType(cp);
            if (type != Character.NON_SPACING_MARK && type != Character.COMBINING_SPACING_MARK
                    && type != Character.ENCLOSING_MARK) {
                return false;
            }
            i += Character.charCount(cp);
        }
        return true;
    }

    private record Local(TextGlyph glyph, double u, double v, double endU) {
    }

    private static List<TextLine> cluster(List<TextGlyph> glyphs, double angle) {
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        List<Local> local = new ArrayList<>(glyphs.size());
        for (TextGlyph g : glyphs) {
            double u = g.x() * cos + g.y() * sin;
            double v = -g.x() * sin + g.y() * cos;
            local.add(new Local(g, u, v, u + g.width()));
        }
        local.sort(Comparator.comparingDouble(Local::v).thenComparingDouble(Local::u));
        List<List<Local>> rows = new ArrayList<>();
        List<Local> current = null;
        double rowV = 0;
        double rowSize = 0;
        for (Local item : local) {
            double size = item.glyph().fontSize();
            if (current != null && Math.abs(item.v() - rowV) <= 0.5 * Math.min(size, rowSize)) {
                current.add(item);
                rowSize = Math.max(rowSize, size);
                continue;
            }
            current = new ArrayList<>();
            current.add(item);
            rows.add(current);
            rowV = item.v();
            rowSize = size;
        }
        List<TextLine> lines = new ArrayList<>();
        for (List<Local> row : rows) {
            row.sort(Comparator.comparingDouble(Local::u).thenComparingInt(l -> l.glyph().sequence()));
            List<Local> piece = new ArrayList<>();
            Local last = null;
            for (Local item : row) {
                if (last != null) {
                    double size = Math.max(last.glyph().fontSize(), item.glyph().fontSize());
                    if (item.glyph().text().equals(last.glyph().text())
                            && Math.abs(item.u() - last.u()) < size * 0.2 && Math.abs(item.v() - last.v()) < size * 0.2) {
                        continue; // overprinted duplicate
                    }
                    if (item.u() - last.endU() > SPLIT_GAP * size) {
                        lines.add(line(piece, angle, cos, sin));
                        piece = new ArrayList<>();
                    }
                }
                piece.add(item);
                last = item;
            }
            if (!piece.isEmpty()) {
                lines.add(line(piece, angle, cos, sin));
            }
        }
        return lines;
    }

    private static TextLine line(List<Local> glyphs, double angle, double cos, double sin) {
        List<TextSpan> spans = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        TextGlyph spanStart = null;
        double spanU = 0;
        double spanEnd = 0;
        double maxSize = 0;
        double baselineSum = 0;
        int sequence = Integer.MAX_VALUE;
        Local previous = null;
        for (Local item : glyphs) {
            TextGlyph g = item.glyph();
            maxSize = Math.max(maxSize, g.fontSize());
            baselineSum += item.v();
            sequence = Math.min(sequence, g.sequence());
            boolean space = false;
            if (previous != null) {
                double size = Math.max(previous.glyph().fontSize(), g.fontSize());
                double gap = item.u() - previous.endU();
                space = gap > SPACE_GAP * size && !previous.glyph().text().endsWith(" ")
                        && !g.text().startsWith(" ");
            }
            if (spanStart != null && !sameStyle(spanStart, g)) {
                if (space) {
                    text.append(' ');
                    space = false;
                }
                spans.add(span(text, spanStart, spanU, spanEnd));
                text.setLength(0);
                spanStart = null;
            }
            if (spanStart == null) {
                spanStart = g;
                spanU = item.u();
            }
            if (space) {
                text.append(' ');
            }
            text.append(g.text());
            spanEnd = Math.max(spanEnd, item.endU());
            previous = item;
        }
        if (spanStart != null) {
            spans.add(span(text, spanStart, spanU, spanEnd));
        }
        Local first = glyphs.get(0);
        double v = baselineSum / glyphs.size();
        double u0 = first.u();
        double u1 = glyphs.stream().mapToDouble(Local::endU).max().orElse(u0);
        if (angle == 0) {
            return new TextLine(List.copyOf(spans), u0, u1, v, maxSize, 0, sequence);
        }
        // Back to display space for rotated text: the line's start point.
        double x = u0 * cos - v * sin;
        double y = u0 * sin + v * cos;
        return new TextLine(List.copyOf(spans), x, x + (u1 - u0), y, maxSize, angle, sequence);
    }

    /**
     * A span of one font. Text drawn in a pre-Unicode Vietnamese font (.VnTime, VNI-Times ...) comes out of the font
     * as the bytes the font draws, so it is decoded here, where a VNI vowel and the mark drawn after it are together,
     * and reported in the Unicode family that looks the same.
     */
    private static TextSpan span(CharSequence text, TextGlyph start, double u, double end) {
        FontInfo font = start.font();
        String value = text.toString();
        var legacy = VietnameseLegacyFont.detect(start.font().baseFont())
                .or(() -> VietnameseLegacyFont.detect(start.font().family()));
        if (legacy.isPresent()) {
            value = legacy.get().toUnicode(value);
            font = font.withFamily(legacy.get().unicodeFamily());
        }
        return new TextSpan(normalize(value), font, start.fontSize(), start.rgb(), u, end);
    }

    private static boolean sameStyle(TextGlyph a, TextGlyph b) {
        return a.font().equals(b.font()) && a.rgb() == b.rgb()
                && Math.abs(a.fontSize() - b.fontSize()) < Math.max(0.5, a.fontSize() * 0.05);
    }

    private static String normalize(CharSequence text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC);
    }

    // ---------------------------------------------------------------------------------------------------------------

    /** Recursive XY cut: a column gutter splits first, else the first wide horizontal gap, else rows top to bottom. */
    static void order(List<TextLine> lines, List<TextLine> out) {
        if (lines.size() <= 1) {
            out.addAll(lines);
            return;
        }
        double size = median(lines);
        List<List<TextLine>> columns = columns(lines, size);
        if (columns != null) {
            for (List<TextLine> column : columns) {
                order(column, out);
            }
            return;
        }
        List<TextLine> sorted = new ArrayList<>(lines);
        sorted.sort(Comparator.comparingDouble(TextLine::top));
        double bottom = sorted.get(0).bottom();
        for (int i = 1; i < sorted.size(); i++) {
            TextLine line = sorted.get(i);
            if (line.top() - bottom > size * 1.0) {
                order(new ArrayList<>(sorted.subList(0, i)), out);
                order(new ArrayList<>(sorted.subList(i, sorted.size())), out);
                return;
            }
            bottom = Math.max(bottom, line.bottom());
        }
        rows(sorted, out);
    }

    /** Rows: lines whose baselines are within half an em are one row, read left to right. */
    private static void rows(List<TextLine> lines, List<TextLine> out) {
        List<TextLine> sorted = new ArrayList<>(lines);
        sorted.sort(Comparator.comparingDouble(TextLine::baseline));
        int start = 0;
        while (start < sorted.size()) {
            TextLine first = sorted.get(start);
            int end = start + 1;
            while (end < sorted.size()
                    && sorted.get(end).baseline() - first.baseline() < first.fontSize() * 0.5) {
                end++;
            }
            List<TextLine> row = new ArrayList<>(sorted.subList(start, end));
            row.sort(Comparator.comparingDouble(TextLine::x));
            out.addAll(row);
            start = end;
        }
    }

    /**
     * Splits at the widest vertical gutter when both sides look like text columns (at least three lines each, and
     * lines on each side wide relative to the region); {@code null} when there is no such gutter.
     */
    private static List<List<TextLine>> columns(List<TextLine> lines, double size) {
        List<TextLine> byX = new ArrayList<>(lines);
        byX.sort(Comparator.comparingDouble(TextLine::x));
        double regionLeft = byX.get(0).x();
        double regionRight = lines.stream().mapToDouble(TextLine::endX).max().orElse(regionLeft);
        double regionWidth = regionRight - regionLeft;
        if (regionWidth <= 0) {
            return null;
        }
        double reach = byX.get(0).endX();
        double bestGap = 0;
        int bestIndex = -1;
        for (int i = 1; i < byX.size(); i++) {
            TextLine line = byX.get(i);
            double gap = line.x() - reach;
            if (gap > size * 0.8 && gap > bestGap) {
                bestGap = gap;
                bestIndex = i;
            }
            reach = Math.max(reach, line.endX());
        }
        if (bestIndex < 0) {
            return null;
        }
        List<TextLine> left = new ArrayList<>(byX.subList(0, bestIndex));
        List<TextLine> right = new ArrayList<>(byX.subList(bestIndex, byX.size()));
        if (left.size() < 3 || right.size() < 3) {
            return null;
        }
        double leftWidth = left.stream().mapToDouble(TextLine::width).average().orElse(0);
        double rightWidth = right.stream().mapToDouble(TextLine::width).average().orElse(0);
        if (leftWidth < regionWidth * 0.25 || rightWidth < regionWidth * 0.25) {
            return null;
        }
        return List.of(left, right);
    }

    private static double median(List<TextLine> lines) {
        double[] sizes = lines.stream().mapToDouble(TextLine::fontSize).sorted().toArray();
        return sizes[sizes.length / 2];
    }
}
