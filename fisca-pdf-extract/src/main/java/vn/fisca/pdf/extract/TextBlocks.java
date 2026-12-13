package vn.fisca.pdf.extract;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Groups a page's text lines into paragraphs ({@link TextBlock}) for editing. Only visible horizontal text counts;
 * rotated text and the invisible text layer of scanned pages are left out.
 *
 * <p>A line joins the paragraph above it when it has about the same size, starts near the same left edge (or within
 * the paragraph's width, for centred and right-aligned text) and sits one line below with the same spacing as the
 * lines before it. A gap wider than about 1.7 lines, a change of size, a switch between an all-bold line and normal
 * text or a jump to another column starts a new block. In justified text, a line that stops well short of the right
 * edge ends its paragraph.
 */
public final class TextBlocks {

    private TextBlocks() {
    }

    public static List<TextBlock> blocks(PageContent page) {
        List<TextGlyph> visible = new ArrayList<>(page.glyphs().size());
        for (TextGlyph glyph : page.glyphs()) {
            if (!glyph.invisible() && glyph.horizontal()) {
                visible.add(glyph);
            }
        }
        PageContent text = new PageContent(page.pageIndex(), page.width(), page.height(), page.displayMatrix(),
                visible, List.of(), 0, 0);
        List<List<TextLine>> groups = new ArrayList<>();
        for (TextLine line : TextLayout.lines(text)) {
            if (!line.horizontal() || line.text().isBlank()) {
                continue;
            }
            List<TextLine> target = null;
            double best = Double.MAX_VALUE;
            for (List<TextLine> group : groups) {
                double score = fit(group, line);
                if (score < best) {
                    best = score;
                    target = group;
                }
            }
            if (target != null) {
                target.add(line);
            } else {
                List<TextLine> group = new ArrayList<>();
                group.add(line);
                groups.add(group);
            }
        }
        List<TextBlock> blocks = new ArrayList<>(groups.size());
        for (List<TextLine> group : groups) {
            for (List<TextLine> paragraph : splitJustified(group)) {
                blocks.add(block(paragraph));
            }
        }
        return blocks;
    }

    /**
     * Justified paragraphs with no space between them look like one block. When most lines of a group reach the right
     * edge, a line that stops well short of it ends a paragraph (as the last line of a justified paragraph does).
     */
    private static List<List<TextLine>> splitJustified(List<TextLine> group) {
        if (group.size() < 3) {
            return List.of(group);
        }
        double right = -Double.MAX_VALUE;
        for (TextLine line : group) {
            right = Math.max(right, line.endX());
        }
        int full = 0;
        for (TextLine line : group) {
            if (line.endX() >= right - line.fontSize() * 0.5) {
                full++;
            }
        }
        if (full < 2 || full * 2 < group.size() - 1) {
            return List.of(group);
        }
        List<List<TextLine>> paragraphs = new ArrayList<>();
        List<TextLine> current = new ArrayList<>();
        for (int i = 0; i < group.size(); i++) {
            TextLine line = group.get(i);
            current.add(line);
            if (i < group.size() - 1 && line.endX() < right - line.fontSize() * 2) {
                paragraphs.add(current);
                current = new ArrayList<>();
            }
        }
        paragraphs.add(current);
        return paragraphs;
    }

    /** How well {@code line} continues {@code group}: lower is better; {@link Double#MAX_VALUE} when it does not. */
    private static double fit(List<TextLine> group, TextLine line) {
        TextLine last = group.get(group.size() - 1);
        double size = last.fontSize();
        if (Math.abs(line.fontSize() - size) > size * 0.15) {
            return Double.MAX_VALUE;
        }
        if (allBold(line) != allBold(last)) {
            return Double.MAX_VALUE;
        }
        double step = line.baseline() - last.baseline();
        if (step < size * 0.9 || step > size * 1.7) {
            return Double.MAX_VALUE;
        }
        if (group.size() >= 2) {
            double previous = last.baseline() - group.get(group.size() - 2).baseline();
            if (Math.abs(step - previous) > previous * 0.2) {
                return Double.MAX_VALUE;
            }
        }
        double left = Double.MAX_VALUE;
        double right = -Double.MAX_VALUE;
        for (TextLine member : group) {
            left = Math.min(left, member.x());
            right = Math.max(right, member.endX());
        }
        double tolerance = size * 2;
        boolean sameLeft = Math.abs(line.x() - left) <= tolerance;
        boolean inside = line.x() >= left - tolerance && line.endX() <= right + tolerance;
        double centre = (line.x() + line.endX()) / 2;
        boolean centred = Math.abs(centre - (last.x() + last.endX()) / 2) <= size;
        if (!sameLeft && !inside && !centred) {
            return Double.MAX_VALUE;
        }
        return Math.abs(step - size * 1.2) + Math.abs(line.x() - left) * 0.1;
    }

    /** True when every visible character of the line is bold: a heading or a label, kept apart from body text. */
    private static boolean allBold(TextLine line) {
        boolean any = false;
        for (TextSpan span : line.spans()) {
            if (span.text().isBlank()) {
                continue;
            }
            if (!span.font().bold()) {
                return false;
            }
            any = true;
        }
        return any;
    }

    private static TextBlock block(List<TextLine> lines) {
        double x = Double.MAX_VALUE;
        double y = Double.MAX_VALUE;
        double right = -Double.MAX_VALUE;
        double bottom = -Double.MAX_VALUE;
        Map<Double, Integer> sizes = new HashMap<>();
        Map<FontInfo, Integer> fonts = new HashMap<>();
        Map<Integer, Integer> colours = new HashMap<>();
        for (TextLine line : lines) {
            x = Math.min(x, line.x());
            y = Math.min(y, line.top());
            right = Math.max(right, line.endX());
            bottom = Math.max(bottom, line.bottom());
            for (TextSpan span : line.spans()) {
                int weight = span.text().strip().length();
                sizes.merge(Math.round(span.fontSize() * 10) / 10.0, weight, Integer::sum);
                fonts.merge(span.font(), weight, Integer::sum);
                colours.merge(span.rgb(), weight, Integer::sum);
            }
        }
        double fontSize = most(sizes, lines.get(0).fontSize());
        double lineHeight = lines.size() > 1
                ? (lines.get(lines.size() - 1).baseline() - lines.get(0).baseline()) / (lines.size() - 1)
                : fontSize * 1.2;
        return new TextBlock(lines, x, y, right - x, bottom - y, fontSize, lineHeight,
                most(fonts, lines.get(0).spans().get(0).font()), most(colours, 0), alignment(lines, x, right, fontSize));
    }

    private static <T> T most(Map<T, Integer> counts, T fallback) {
        T best = fallback;
        int count = -1;
        for (Map.Entry<T, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > count) {
                best = entry.getKey();
                count = entry.getValue();
            }
        }
        return best;
    }

    private static TextBlock.Alignment alignment(List<TextLine> lines, double left, double right, double size) {
        if (lines.size() < 2) {
            return TextBlock.Alignment.LEFT;
        }
        double tolerance = size * 0.5;
        boolean lefts = true;
        boolean rights = true;
        boolean centres = true;
        boolean fullButLast = true;
        double middle = (left + right) / 2;
        for (int i = 0; i < lines.size(); i++) {
            TextLine line = lines.get(i);
            // The first line of a paragraph may be indented
            lefts &= i == 0 || Math.abs(line.x() - left) <= tolerance;
            rights &= Math.abs(line.endX() - right) <= tolerance;
            centres &= Math.abs((line.x() + line.endX()) / 2 - middle) <= tolerance;
            if (i < lines.size() - 1) {
                fullButLast &= Math.abs(line.endX() - right) <= tolerance;
            }
        }
        if (lefts && rights) {
            return TextBlock.Alignment.JUSTIFY;
        }
        if (lefts && fullButLast && lines.size() > 2) {
            return TextBlock.Alignment.JUSTIFY;
        }
        if (lefts) {
            return TextBlock.Alignment.LEFT;
        }
        if (centres) {
            return TextBlock.Alignment.CENTER;
        }
        if (rights) {
            return TextBlock.Alignment.RIGHT;
        }
        return TextBlock.Alignment.LEFT;
    }
}
