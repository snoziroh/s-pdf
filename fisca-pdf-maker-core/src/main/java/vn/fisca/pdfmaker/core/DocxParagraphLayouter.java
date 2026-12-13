package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.IBody;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.w3c.dom.Element;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Breaks a DOCX paragraph into lines the way Word does.
 *
 * <p>Horizontal positions come from Noto Sans advance widths; vertical
 * metrics come from the requested font family. Lines break after spaces and
 * after hyphens inside words; a word wider than the line is split by
 * characters. Positions are relative to the left edge of the container
 * (page text area or cell content box).</p>
 */
final class DocxParagraphLayouter {

    private static final float EPSILON = 0.05f;

    /**
     * Narrowest a space on a justified line may become: three quarters of its
     * own width. Measured on 1,663 justified lines Word exported from a probe
     * that walks the right indent past every break (docs/FIDELITY_MEASUREMENT.md).
     */
    private static final float JUSTIFIED_SPACE_SHRINK = 0.25f;

    /**
     * Word narrows the spaces to keep a word only while that costs at most
     * half of the widening it saves: the same measurements show a word kept
     * whenever {@code narrowing <= 0.5 * widening} and dropped above it.
     */
    private static final float NARROWING_TO_WIDENING = 0.5f;

    /** Advance of a sizeAuto FORMCHECKBOX, in font sizes (measured from Word PDF output). */
    static final float CHECK_BOX_ADVANCE = 1.0f;

    private final RenderFontKit fonts;
    private final DocxStyles styles;
    private final DocxRunStyleResolver runStyles;
    private final DocxParagraphStyleResolver paragraphStyles;
    private final DocxNumbering numbering;
    private final DocxInlineCollector collector;
    private final Map<RenderFontResource, Map<Integer, Float>> advances = new HashMap<>();

    DocxParagraphLayouter(
            RenderFontKit fonts,
            DocxStyles styles,
            DocxRunStyleResolver runStyles,
            DocxParagraphStyleResolver paragraphStyles,
            DocxNumbering numbering
    ) {
        this.fonts = fonts;
        this.styles = styles;
        this.runStyles = runStyles;
        this.paragraphStyles = paragraphStyles;
        this.numbering = numbering;
        this.collector = new DocxInlineCollector(runStyles);
    }

    DocxParagraphStyleResolver.ResolvedParagraphStyle style(
            XWPFParagraph paragraph,
            String tableStyleId
    ) {
        return paragraphStyles.resolve(paragraph, tableStyleId, numbering);
    }

    /**
     * Lays out a paragraph. Dynamic fields are measured with
     * {@code fieldValues}, which is re-evaluated when the line is drawn.
     */
    LaidParagraph layout(
            XWPFParagraph paragraph,
            String tableStyleId,
            float width,
            FieldValues fieldValues
    ) throws IOException {
        DocxParagraphStyleResolver.ResolvedParagraphStyle style =
                style(paragraph, tableStyleId);
        DocxRunStyleResolver.ResolvedRunStyle markStyle =
                runStyles.resolveParagraphMark(paragraph, tableStyleId);
        List<DocxInlineCollector.Inline> inlines = inlines(paragraph, tableStyleId);
        List<DocxInlineCollector.DocxAnchor> anchors = new ArrayList<>();
        List<PastedRows> pastedRows = new ArrayList<>();
        Label label = label(paragraph, style, tableStyleId);

        LineBuilder builder = new LineBuilder(style, markStyle, width);

        if (label != null) {
            builder.placeLabel(label);
        }

        WordBuilder word = new WordBuilder();

        for (DocxInlineCollector.Inline inline : inlines) {
            switch (inline) {
                case DocxInlineCollector.Text text -> word.addText(text.text(), text.style(), builder);
                case DocxInlineCollector.Field field -> word.addField(field, fieldValues, builder);
                case DocxInlineCollector.CheckBox checkBox -> word.addCheckBox(checkBox, builder);
                case DocxInlineCollector.Tab tab -> {
                    word.flush(builder);
                    builder.tab(tab.style());
                }
                case DocxInlineCollector.Break lineBreak -> {
                    word.flush(builder);
                    builder.explicitBreak(lineBreak.page(), lineBreak.style(), lineBreak.column());
                }
                case DocxInlineCollector.TableRows rows -> {
                    word.flush(builder);
                    pastedRows.add(new PastedRows(builder.breakForRows(), rows.rows(), paragraph.getBody()));
                }
                case DocxInlineCollector.Picture picture -> {
                    word.flush(builder);
                    builder.picture(picture.picture(), picture.style());
                }
                case DocxInlineCollector.Anchor anchor -> anchors.add(anchor.anchor());
            }
        }

        word.flush(builder);
        builder.finishParagraph();

        return new LaidParagraph(style, builder.lines, anchors, markStyle, List.copyOf(pastedRows));
    }

    /**
     * Whether Word gives the paragraph no height at all: its mark carries
     * {@code w:vanish} and nothing visible is left in it, so the hidden mark
     * folds the paragraph into the next one instead of showing an empty line.
     */
    boolean hidden(XWPFParagraph paragraph, String tableStyleId) throws IOException {
        return runStyles.resolveParagraphMark(paragraph, tableStyleId).hidden()
                && inlines(paragraph, tableStyleId).isEmpty();
    }

    /** Minimum width needed by the longest unbreakable part of a paragraph. */
    float minimumWidth(XWPFParagraph paragraph, String tableStyleId) throws IOException {
        DocxParagraphStyleResolver.ResolvedParagraphStyle style =
                style(paragraph, tableStyleId);
        float longest = 0.0f;
        float current = 0.0f;

        for (DocxInlineCollector.Inline inline : inlines(paragraph, tableStyleId)) {
            if (inline instanceof DocxInlineCollector.Text text) {
                String value = printable(text.text(), text.style());

                for (int offset = 0; offset < value.length(); ) {
                    int codePoint = value.codePointAt(offset);
                    offset += Character.charCount(codePoint);

                    if (Character.isWhitespace(codePoint) || codePoint == 0xA0) {
                        longest = Math.max(longest, current);
                        current = 0.0f;
                    } else {
                        current += width(new String(Character.toChars(codePoint)), text.style());

                        if (codePoint == '-') {
                            longest = Math.max(longest, current);
                            current = 0.0f;
                        }
                    }
                }
            } else if (inline instanceof DocxInlineCollector.CheckBox checkBox) {
                current += checkBox.style().glyphSize() * CHECK_BOX_ADVANCE;
            } else if (inline instanceof DocxInlineCollector.Picture picture) {
                longest = Math.max(longest, Math.max(current, picture.picture().width()));
                current = 0.0f;
            } else {
                longest = Math.max(longest, current);
                current = 0.0f;
            }
        }

        longest = Math.max(longest, current);

        return longest
                + Math.max(style.indentLeft(), style.indentLeft() + style.indentFirstLine())
                + style.indentRight();
    }

    private Label label(
            XWPFParagraph paragraph,
            DocxParagraphStyleResolver.ResolvedParagraphStyle style,
            String tableStyleId
    ) {
        if (style.numId() == null) {
            return null;
        }

        /*
         * An empty paragraph that only carries a section break shows no
         * number: hd-hkd.docx ends its two-column section with an empty
         * Heading 2 whose "5." is missing from Word's PDF.
         */
        if (paragraph.getCTP().isSetPPr() && paragraph.getCTP().getPPr().isSetSectPr()
                && DocxBlockLayouter.isEmptyParagraph(paragraph)) {
            return null;
        }

        DocxNumbering.Level level = numbering.level(style.numId(), style.numLevel());

        if (level == null) {
            return null;
        }

        String text = numbering.nextLabel(style.numId(), style.numLevel(), level);

        if (text == null) {
            return null;
        }

        DocxRunStyleResolver.ResolvedRunStyle labelStyle =
                runStyles.resolveNumberingLabel(paragraph, tableStyleId, level.runProperties());

        /*
         * Word draws the label of a level whose font is missing in the
         * paragraph mark's font, glyph and line height alike: the "Noto Sans
         * Symbols" bullets of YeuCauTamDungDungChuKySo-CSG-2.docx print in
         * Times New Roman. A stand-in family lacked the glyph and made each
         * bullet line 2.8pt taller.
         */
        if (!fonts.available(labelStyle.fontFamily())) {
            DocxRunStyleResolver.ResolvedRunStyle markFace = runStyles.resolveNumberingLabel(
                    paragraph, tableStyleId, withoutFonts(level.runProperties()));

            if (fonts.available(markFace.fontFamily())
                    && fonts.canEncode(RenderFontKit.sanitize(text), font(markFace))) {
                labelStyle = markFace;
            }
        }

        // Word prints the label in capitals when the paragraph's run properties carry w:caps:
        // "Phần %1." of a Heading 4 with caps reads "PHẦN 1." in HĐ Cường Quốc.docx.
        if (labelStyle.caps()) {
            text = text.toUpperCase(Locale.ROOT);
        }

        return new Label(text, labelStyle, level.suffix(), level.justification());
    }

    private static Element withoutFonts(Element runProperties) {
        if (runProperties == null) {
            return null;
        }

        Element copy = (Element) runProperties.cloneNode(true);
        Element fonts = DocxStyles.child(copy, "rFonts");

        while (fonts != null) {
            copy.removeChild(fonts);
            fonts = DocxStyles.child(copy, "rFonts");
        }

        return copy;
    }

    RenderFontResource font(DocxRunStyleResolver.ResolvedRunStyle style) {
        if (style.glyphFallback() > 0) {
            RenderFontResource fallback = fonts.glyphFallback(style.glyphFallback());

            if (fallback != null) {
                return fallback;
            }
        }

        return fonts.select(style.fontFamily(), style.bold(), style.italic());
    }

    /**
     * The paragraph's inlines with every stretch of characters the run's font
     * has no glyph for moved to a run of the glyph fallback font, as Word
     * draws ☐ or → of a Cambria run in Segoe UI Symbol. The pieces stay one
     * word: only a space breaks a word.
     */
    private List<DocxInlineCollector.Inline> inlines(XWPFParagraph paragraph, String tableStyleId)
            throws IOException {
        List<DocxInlineCollector.Inline> inlines = collector.collect(paragraph, tableStyleId);
        List<DocxInlineCollector.Inline> result = null;

        for (int index = 0; index < inlines.size(); index++) {
            DocxInlineCollector.Inline inline = inlines.get(index);
            List<DocxInlineCollector.Inline> split = inline instanceof DocxInlineCollector.Text text
                    ? withGlyphFallback(text)
                    : null;

            if (split != null && result == null) {
                result = new ArrayList<>(inlines.subList(0, index));
            }

            if (split != null) {
                result.addAll(split);
            } else if (result != null) {
                result.add(inline);
            }
        }

        return result == null ? inlines : result;
    }

    /** Null when every character of the text has a glyph in the run's font. */
    private List<DocxInlineCollector.Inline> withGlyphFallback(DocxInlineCollector.Text text) {
        if (text.style().glyphFallback() > 0) {
            return null;
        }

        String value = RenderFontKit.sanitize(text.text());
        RenderFontResource font = font(text.style());
        List<DocxInlineCollector.Inline> pieces = new ArrayList<>();
        StringBuilder segment = new StringBuilder();
        int segmentFallback = 0;

        for (int offset = 0; offset < value.length(); ) {
            int codePoint = value.codePointAt(offset);
            offset += Character.charCount(codePoint);
            int fallback = fonts.glyphFallbackFor(codePoint, font);

            if (fallback == 0 && segmentFallback > 0 && RenderFontKit.isMark(codePoint)) {
                // A combining mark stays with the letter it sits on.
                fallback = segmentFallback;
            }

            if (!segment.isEmpty() && fallback != segmentFallback) {
                pieces.add(glyphRun(segment.toString(), text.style(), segmentFallback));
                segment.setLength(0);
            }

            segmentFallback = fallback;
            segment.appendCodePoint(codePoint);
        }

        if (pieces.isEmpty() && segmentFallback == 0) {
            return null;
        }

        pieces.add(glyphRun(segment.toString(), text.style(), segmentFallback));

        return pieces;
    }

    private static DocxInlineCollector.Text glyphRun(
            String text, DocxRunStyleResolver.ResolvedRunStyle style, int fallback) {
        return new DocxInlineCollector.Text(text, fallback > 0 ? style.withGlyphFallback(fallback) : style);
    }

    RenderFontKit fonts() {
        return fonts;
    }

    String printable(String text, DocxRunStyleResolver.ResolvedRunStyle style) {
        return fonts.printable(RenderFontKit.sanitize(text).replace('\t', ' '), font(style));
    }

    /** Advance width of already printable text. */
    float width(String text, DocxRunStyleResolver.ResolvedRunStyle style) throws IOException {
        RenderFontResource font = font(style);
        Map<Integer, Float> cache = advances.computeIfAbsent(font, ignored -> new HashMap<>());
        float units = 0.0f;
        int count = 0;

        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            count++;

            Float advance = cache.get(codePoint);

            if (advance == null) {
                advance = (float) vn.fisca.font.TextMeasurer.pdfAdvance(font.face(), codePoint);
                cache.put(codePoint, advance);
            }

            units += advance;
        }

        return units / 1000.0f * style.glyphSize() + style.characterSpacing() * count;
    }

    /** Current page numbers for PAGE and NUMPAGES fields. */
    interface FieldValues {
        int pageNumber();

        int pageCount();

        FieldValues PLACEHOLDER = new FieldValues() {
            @Override
            public int pageNumber() {
                return 1;
            }

            @Override
            public int pageCount() {
                return 1;
            }
        };
    }

    record Label(
            String text,
            DocxRunStyleResolver.ResolvedRunStyle style,
            String suffix,
            String justification
    ) {
    }

    /**
     * A laid out paragraph.
     *
     * @param markStyle paragraph mark formatting
     * @param pastedRows table rows REF fields insert between the lines
     */
    record LaidParagraph(
            DocxParagraphStyleResolver.ResolvedParagraphStyle style,
            List<Line> lines,
            List<DocxInlineCollector.DocxAnchor> anchors,
            DocxRunStyleResolver.ResolvedRunStyle markStyle,
            List<PastedRows> pastedRows
    ) {
    }

    /**
     * Table rows placed before line {@code beforeLine} of their paragraph, or
     * after its last line when {@code beforeLine} equals the line count.
     *
     * @param owner body of the paragraph, which the pasted table belongs to
     */
    record PastedRows(int beforeLine, DocxBookmarks.TableRows rows, IBody owner) {
    }

    /**
     * One line box.
     *
     * @param height line height after line spacing
     * @param baseline distance from line top to baseline
     * @param ascent largest ascent of the line content
     * @param descent largest descent of the line content
     * @param pageBreakAfter whether an explicit page or column break ends the line
     * @param columnBreakAfter whether that break is a column break
     */
    record Line(
            float height,
            float baseline,
            float ascent,
            float descent,
            List<Glyphs> glyphs,
            List<PlacedPicture> pictures,
            boolean pageBreakAfter,
            boolean columnBreakAfter
    ) {
    }

    /**
     * Text drawn with one style. {@code field} marks a PAGE or NUMPAGES
     * value that is re-evaluated when drawn. {@code leader} marks the empty
     * span a tab jumps over, filled with that character when drawn.
     */
    record Glyphs(
            float x,
            String text,
            DocxRunStyleResolver.ResolvedRunStyle style,
            float width,
            boolean spacesOnly,
            DocxInlineCollector.Field field,
            DocxInlineCollector.CheckBox checkBox,
            String leader
    ) {
        Glyphs(
                float x,
                String text,
                DocxRunStyleResolver.ResolvedRunStyle style,
                float width,
                boolean spacesOnly,
                DocxInlineCollector.Field field,
                DocxInlineCollector.CheckBox checkBox
        ) {
            this(x, text, style, width, spacesOnly, field, checkBox, null);
        }

        static Glyphs leader(float from, float to, String leader, DocxRunStyleResolver.ResolvedRunStyle style) {
            return new Glyphs(from, "", style, to - from, false, null, null, leader);
        }

        Glyphs shifted(float offset) {
            return new Glyphs(x + offset, text, style, width, spacesOnly, field, checkBox, leader);
        }
    }

    /** The character Word repeats for a tab leader, or {@code null} for none. */
    static String leaderCharacter(String leader) {
        if (leader == null) {
            return null;
        }

        return switch (leader) {
            case "dot" -> ".";
            case "hyphen" -> "-";
            case "underscore", "heavy" -> "_";
            case "middleDot" -> "·";
            default -> null;
        };
    }

    record PlacedPicture(float x, DocxInlineCollector.DocxPicture picture, float width, float height) {
        PlacedPicture shifted(float offset) {
            return new PlacedPicture(x + offset, picture, width, height);
        }
    }

    /**
     * Groups text into words: non-space text followed by spaces. Words break
     * after spaces and after hyphens.
     */
    private final class WordBuilder {

        private final List<Glyphs> pieces = new ArrayList<>();
        private final List<Glyphs> spaces = new ArrayList<>();

        void addText(String raw, DocxRunStyleResolver.ResolvedRunStyle style, LineBuilder builder)
                throws IOException {
            String text = printable(raw, style);
            StringBuilder segment = new StringBuilder();
            boolean segmentIsSpace = false;

            for (int offset = 0; offset < text.length(); ) {
                int codePoint = text.codePointAt(offset);
                offset += Character.charCount(codePoint);
                boolean isSpace = codePoint == ' ';

                if (!segment.isEmpty() && isSpace != segmentIsSpace) {
                    append(segment.toString(), segmentIsSpace, style, builder);
                    segment.setLength(0);
                }

                segmentIsSpace = isSpace;
                segment.appendCodePoint(codePoint);

                if (!isSpace && (codePoint == '-' || codePoint == '‐')
                        && offset < text.length() && text.charAt(offset) != ' ') {
                    append(segment.toString(), false, style, builder);
                    segment.setLength(0);
                    flush(builder);
                }
            }

            if (!segment.isEmpty()) {
                append(segment.toString(), segmentIsSpace, style, builder);
            }
        }

        void addField(DocxInlineCollector.Field field, FieldValues values, LineBuilder builder)
                throws IOException {
            if (!spaces.isEmpty()) {
                flush(builder);
            }

            String text = Integer.toString(field.totalPages() ? values.pageCount() : values.pageNumber());
            pieces.add(new Glyphs(0.0f, text, field.style(), width(text, field.style()), false, field, null));
        }

        /** A check box is one unbreakable character-sized square. */
        void addCheckBox(DocxInlineCollector.CheckBox checkBox, LineBuilder builder) throws IOException {
            if (!spaces.isEmpty()) {
                flush(builder);
            }

            float size = checkBox.style().glyphSize();
            pieces.add(new Glyphs(0.0f, "", checkBox.style(), size * CHECK_BOX_ADVANCE, false, null, checkBox));
        }

        private void append(
                String text,
                boolean isSpace,
                DocxRunStyleResolver.ResolvedRunStyle style,
                LineBuilder builder
        ) throws IOException {
            if (!isSpace && !spaces.isEmpty()) {
                flush(builder);
            }

            Glyphs glyphs = new Glyphs(0.0f, text, style, width(text, style), isSpace, null, null);

            if (isSpace) {
                spaces.add(glyphs);
            } else {
                pieces.add(glyphs);
            }
        }

        void flush(LineBuilder builder) throws IOException {
            if (pieces.isEmpty() && spaces.isEmpty()) {
                return;
            }

            builder.word(new ArrayList<>(pieces), new ArrayList<>(spaces));
            pieces.clear();
            spaces.clear();
        }
    }

    private final class LineBuilder {

        private final DocxParagraphStyleResolver.ResolvedParagraphStyle style;
        private final DocxRunStyleResolver.ResolvedRunStyle markStyle;
        private final float right;
        private final List<Line> lines = new ArrayList<>();

        private List<Glyphs> glyphs = new ArrayList<>();
        private List<PlacedPicture> pictures = new ArrayList<>();
        private float lineStart;
        private float x;
        private float contentEnd;
        private boolean hasContent;
        private int justifyFrom;
        private PendingTab pendingTab;
        private DocxRunStyleResolver.ResolvedRunStyle lastStyle;
        private boolean columnBreak;

        LineBuilder(
                DocxParagraphStyleResolver.ResolvedParagraphStyle style,
                DocxRunStyleResolver.ResolvedRunStyle markStyle,
                float width
        ) {
            this.style = style;
            this.markStyle = markStyle;
            this.right = width - style.indentRight();
            this.lineStart = style.indentLeft() + style.indentFirstLine();
            this.x = lineStart;
            this.contentEnd = lineStart;
        }

        void placeLabel(Label label) throws IOException {
            String text = printable(label.text(), label.style());
            float labelWidth = width(text, label.style());
            float position = lineStart;

            if ("right".equals(label.justification()) || "end".equals(label.justification())) {
                position -= labelWidth;
            } else if ("center".equals(label.justification())) {
                position -= labelWidth / 2.0f;
            }

            glyphs.add(new Glyphs(position, text, label.style(), labelWidth, false, null, null));
            x = position + labelWidth;
            contentEnd = x;
            hasContent = true;
            lastStyle = label.style();

            switch (label.suffix()) {
                case "space" -> {
                    float space = width(" ", label.style());
                    x += space;
                }
                case "nothing" -> {
                }
                default -> {
                    Float stop = nextTabStop(x, true);
                    DocxParagraphStyleResolver.TabStop custom = customStopAt(stop);

                    if (stop != null && custom != null) {
                        addLeader(x, stop, leaderCharacter(custom.leader()), label.style());
                    }

                    x = stop == null ? x : stop;
                }
            }

            justifyFrom = glyphs.size();
        }

        void word(List<Glyphs> pieces, List<Glyphs> spaces) throws IOException {
            float wordWidth = 0.0f;

            for (Glyphs piece : pieces) {
                wordWidth += piece.width();
            }

            if (!pieces.isEmpty() && x + wordWidth > right + EPSILON && !narrowsToKeep(wordWidth)) {
                if (hasContent) {
                    finishLine(false, false);
                }

                if (x + wordWidth > right + EPSILON) {
                    pieces = splitLongWord(pieces);
                    wordWidth = 0.0f;

                    for (Glyphs piece : pieces) {
                        wordWidth += piece.width();
                    }
                }
            }

            for (Glyphs piece : pieces) {
                glyphs.add(piece.shifted(x));
                x += piece.width();
                lastStyle = piece.style();
            }

            if (!pieces.isEmpty()) {
                contentEnd = x;
                hasContent = true;
            }

            for (Glyphs space : spaces) {
                glyphs.add(space.shifted(x));
                x += space.width();
                lastStyle = space.style();
                hasContent = true;
            }
        }

        /**
         * Whether Word would narrow the spaces of this justified line to keep
         * a word that runs past the right edge.
         *
         * <p>Word weighs the two lines it can produce. Keeping the word
         * narrows every space of the line by {@code narrowing}; dropping it
         * widens the spaces of the shorter line by {@code widening}. Word
         * keeps the word while the narrowing stays within a quarter of a space
         * and within half the widening it saves.</p>
         */
        private boolean narrowsToKeep(float wordWidth) {
            if (style.alignment() != DocxParagraphStyleResolver.Alignment.JUSTIFY) {
                return false;
            }

            float spacesBeforeWord = 0.0f;
            float spacesOnShorterLine = 0.0f;

            for (int index = justifyFrom; index < glyphs.size(); index++) {
                Glyphs glyph = glyphs.get(index);

                if (!glyph.spacesOnly()) {
                    continue;
                }

                spacesBeforeWord += glyph.width();
                // Spaces after the last word do not hold the shorter line apart: they hang past the edge.
                spacesOnShorterLine = glyph.x() < contentEnd ? spacesBeforeWord : spacesOnShorterLine;
            }

            if (spacesBeforeWord <= 0.0f) {
                return false;
            }

            float narrowing = (x + wordWidth - right) / spacesBeforeWord;

            if (narrowing > JUSTIFIED_SPACE_SHRINK) {
                return false;
            }

            if (spacesOnShorterLine <= 0.0f) {
                return true;
            }

            float widening = (right - contentEnd) / spacesOnShorterLine;

            return narrowing <= NARROWING_TO_WIDENING * widening;
        }

        /** Places the characters of an over-long word, wrapping as needed. */
        private List<Glyphs> splitLongWord(List<Glyphs> pieces) throws IOException {
            List<Glyphs> remaining = new ArrayList<>(pieces);

            while (!remaining.isEmpty()) {
                Glyphs piece = remaining.getFirst();
                String text = piece.text();
                int accepted = 0;
                float acceptedWidth = 0.0f;

                for (int offset = 0; offset < text.length(); ) {
                    int codePoint = text.codePointAt(offset);
                    int next = offset + Character.charCount(codePoint);
                    float candidate = width(text.substring(0, next), piece.style());

                    if (x + candidate > right + EPSILON) {
                        break;
                    }

                    accepted = next;
                    acceptedWidth = candidate;
                    offset = next;
                }

                if (accepted == text.length()) {
                    glyphs.add(piece.shifted(x));
                    x += piece.width();
                    contentEnd = x;
                    hasContent = true;
                    remaining.removeFirst();
                    continue;
                }

                if (accepted == 0 && !hasContent) {
                    accepted = Character.charCount(text.codePointAt(0));
                    acceptedWidth = width(text.substring(0, accepted), piece.style());
                }

                if (accepted > 0) {
                    glyphs.add(new Glyphs(x, text.substring(0, accepted), piece.style(),
                            acceptedWidth, false, null, null));
                    x += acceptedWidth;
                    contentEnd = x;
                    hasContent = true;
                    String rest = text.substring(accepted);
                    remaining.set(0, new Glyphs(0.0f, rest, piece.style(), width(rest, piece.style()),
                            false, null, null));
                }

                finishLine(false, false);
            }

            return List.of();
        }

        void tab(DocxRunStyleResolver.ResolvedRunStyle tabStyle) throws IOException {
            resolvePendingTab();
            Float stop = nextTabStop(x, false);

            if (stop == null) {
                if (hasContent) {
                    finishLine(false, false);
                }

                stop = nextTabStop(x, false);
            }

            DocxParagraphStyleResolver.TabStop custom = customStopAt(stop);
            float target = stop == null ? x : stop;
            String leader = custom == null ? null : leaderCharacter(custom.leader());

            if (custom != null
                    && (custom.type() == DocxParagraphStyleResolver.TabType.RIGHT
                    || custom.type() == DocxParagraphStyleResolver.TabType.CENTER
                    || custom.type() == DocxParagraphStyleResolver.TabType.DECIMAL)) {
                pendingTab = new PendingTab(custom.type(), target, glyphs.size(), pictures.size(), x,
                        leader, tabStyle);
            } else {
                addLeader(x, target, leader, tabStyle);
                x = target;
            }

            hasContent = true;
            lastStyle = tabStyle;
            justifyFrom = glyphs.size();
        }

        private DocxParagraphStyleResolver.TabStop customStopAt(Float position) {
            if (position == null) {
                return null;
            }

            for (DocxParagraphStyleResolver.TabStop stop : style.tabs()) {
                if (Math.abs(stop.position() - position) < 0.01f) {
                    return stop;
                }
            }

            return null;
        }

        private void resolvePendingTab() {
            if (pendingTab == null) {
                return;
            }

            float segment = contentEnd - pendingTab.startX();
            float start = switch (pendingTab.type()) {
                case CENTER -> pendingTab.position() - segment / 2.0f;
                default -> pendingTab.position() - segment;
            };
            float shift = Math.max(0.0f, start - pendingTab.startX());

            for (int index = pendingTab.glyphIndex(); index < glyphs.size(); index++) {
                glyphs.set(index, glyphs.get(index).shifted(shift));
            }

            for (int index = pendingTab.pictureIndex(); index < pictures.size(); index++) {
                pictures.set(index, pictures.get(index).shifted(shift));
            }

            x += shift;
            contentEnd += shift;

            if (pendingTab.leader() != null && shift > 0.0f) {
                glyphs.add(pendingTab.glyphIndex(), Glyphs.leader(pendingTab.startX(),
                        pendingTab.startX() + shift, pendingTab.leader(), pendingTab.style()));
            }

            pendingTab = null;
        }

        private void addLeader(float from, float to, String leader, DocxRunStyleResolver.ResolvedRunStyle tabStyle) {
            if (leader != null && to > from) {
                glyphs.add(Glyphs.leader(from, to, leader, tabStyle));
            }
        }

        /**
         * Returns the next tab stop after {@code position}, or {@code null}
         * when it lies beyond the right indent.
         */
        private Float nextTabStop(float position, boolean labelSuffix) {
            Float best = null;
            boolean custom = false;

            for (DocxParagraphStyleResolver.TabStop stop : style.tabs()) {
                if (stop.type() != DocxParagraphStyleResolver.TabType.BAR
                        && stop.position() > position + EPSILON) {
                    best = stop.position();
                    custom = true;
                    break;
                }
            }

            if (style.indentFirstLine() < 0.0f && style.indentLeft() > position + EPSILON) {
                custom = best != null && best < style.indentLeft();
                best = best == null ? style.indentLeft() : Math.min(best, style.indentLeft());
            }

            // Word honours an explicit stop past the right indent; the text runs into the margin.
            if (custom) {
                return best;
            }

            if (best == null) {
                float interval = styles.defaultTabStop();
                float lastCustom = style.tabs().isEmpty() ? 0.0f : style.tabs().getLast().position();
                float from = Math.max(position, lastCustom);
                float stop = (float) (Math.floor((from + EPSILON) / interval) + 1) * interval;
                best = stop;
            }

            if (best > right + EPSILON && !labelSuffix) {
                return hasContent && position > lineStart + EPSILON ? null : best;
            }

            return best;
        }

        void picture(DocxInlineCollector.DocxPicture picture, DocxRunStyleResolver.ResolvedRunStyle pictureStyle)
                throws IOException {
            float[] size = pictureSize(picture);

            if (hasContent && x + size[0] > right + EPSILON) {
                finishLine(false, false);
            }

            pictures.add(new PlacedPicture(x, picture, size[0], size[1]));
            x += size[0];
            contentEnd = x;
            hasContent = true;
            lastStyle = pictureStyle;
        }

        void explicitBreak(
                boolean page,
                DocxRunStyleResolver.ResolvedRunStyle breakStyle,
                boolean column
        ) throws IOException {
            if (!hasContent) {
                lastStyle = breakStyle;
            }

            columnBreak = column;
            finishLine(true, page);
        }

        /**
         * Ends the current line for pasted table rows and returns the index
         * of the line that follows them. The text after the rows starts a
         * new line, as Word breaks the paragraph around the table.
         */
        int breakForRows() throws IOException {
            if (hasContent) {
                finishLine(true, false);
            }

            return lines.size();
        }

        void finishParagraph() throws IOException {
            if (hasContent || lines.isEmpty()) {
                finishLine(true, false);
            }
        }

        private void finishLine(boolean lastOfParagraphOrBreak, boolean pageBreak) throws IOException {
            resolvePendingTab();

            float ascent = 0.0f;
            float descent = 0.0f;
            boolean measured = false;

            for (Glyphs glyph : glyphs) {
                if (glyph.leader() != null) {
                    continue;
                }

                DocxRunStyleResolver.ResolvedRunStyle glyphStyle = glyph.style();
                DocxFontMetrics.Metrics metrics = glyphStyle.metrics();
                ascent = Math.max(ascent, metrics.ascent() * glyphStyle.glyphSize() + glyphStyle.baselineShift());
                descent = Math.max(descent, metrics.descent() * glyphStyle.glyphSize() - glyphStyle.baselineShift());
                measured = true;
            }

            float textHeight;

            if (measured) {
                textHeight = ascent + descent;
            } else {
                DocxRunStyleResolver.ResolvedRunStyle emptyStyle = lastStyle == null ? markStyle : lastStyle;
                DocxFontMetrics.Metrics metrics = emptyStyle.metrics();
                textHeight = (metrics.ascent() + metrics.descent()) * emptyStyle.fontSize();

                if (pictures.isEmpty()) {
                    ascent = metrics.ascent() * emptyStyle.fontSize();
                    descent = metrics.descent() * emptyStyle.fontSize();
                }
            }

            for (PlacedPicture picture : pictures) {
                ascent = Math.max(ascent, picture.height());
            }

            float natural = ascent + descent;
            /*
             * Proportional spacing adds (multiple - 1) text lines, whatever
             * sits on the line: measured in Word, a 100pt and a 30pt inline
             * picture both grow by 1.92pt from single to 1.15 spacing, and
             * by 13.3pt at double. Scaling the picture itself pushed the
             * 665pt diagram of Certificate_Flow_Design.docx off its page.
             */
            float height = switch (style.lineRule()) {
                case EXACT -> style.line();
                case AT_LEAST -> Math.max(natural, style.line());
                case AUTO -> natural + textHeight * (style.line() - 1.0f);
            };

            /*
             * Word keeps the baseline one ascent below the line top for
             * proportional spacing and adds the extra space below the text.
             * Exact and minimum heights align the text to the line bottom.
             */
            float baseline = style.lineRule() == DocxParagraphStyleResolver.LineRule.AUTO
                    ? ascent
                    : height - descent;

            List<Glyphs> placed = glyphs;
            List<PlacedPicture> placedPictures = pictures;
            float free = right - contentEnd;

            // An overfull justified line has its spaces narrowed, even when it ends the paragraph.
            if (style.alignment() == DocxParagraphStyleResolver.Alignment.JUSTIFY
                    && (free < -EPSILON || !lastOfParagraphOrBreak && free > 0.0f)) {
                placed = justify(glyphs, free);
            } else if (free > 0.0f
                    && (style.alignment() == DocxParagraphStyleResolver.Alignment.RIGHT
                    || style.alignment() == DocxParagraphStyleResolver.Alignment.CENTER)) {
                float shift = style.alignment() == DocxParagraphStyleResolver.Alignment.RIGHT
                        ? free
                        : free / 2.0f;
                placed = new ArrayList<>(glyphs.size());
                placedPictures = new ArrayList<>(pictures.size());

                for (Glyphs glyph : glyphs) {
                    placed.add(glyph.shifted(shift));
                }

                for (PlacedPicture picture : pictures) {
                    placedPictures.add(picture.shifted(shift));
                }
            }

            lines.add(new Line(height, baseline, ascent, descent,
                    List.copyOf(placed), List.copyOf(placedPictures), pageBreak, pageBreak && columnBreak));
            columnBreak = false;

            glyphs = new ArrayList<>();
            pictures = new ArrayList<>();
            lineStart = style.indentLeft();
            x = lineStart;
            contentEnd = lineStart;
            hasContent = false;
            justifyFrom = 0;
        }

        /** Widens the spaces between words after the last tab. */
        private List<Glyphs> justify(List<Glyphs> line, float free) {
            int lastContent = -1;

            for (int index = line.size() - 1; index >= 0; index--) {
                if (!line.get(index).spacesOnly()) {
                    lastContent = index;
                    break;
                }
            }

            int spaceCount = 0;

            for (int index = justifyFrom; index < lastContent; index++) {
                if (line.get(index).spacesOnly()) {
                    spaceCount += line.get(index).text().length();
                }
            }

            if (spaceCount == 0) {
                return line;
            }

            float perSpace = free / spaceCount;
            float shift = 0.0f;
            List<Glyphs> result = new ArrayList<>(line.size());

            for (int index = 0; index < line.size(); index++) {
                Glyphs glyph = line.get(index);
                result.add(glyph.shifted(shift));

                if (index >= justifyFrom && index < lastContent && glyph.spacesOnly()) {
                    shift += perSpace * glyph.text().length();
                }
            }

            return result;
        }
    }

    float[] pictureSize(DocxInlineCollector.DocxPicture picture) throws IOException {
        if (picture.width() > 0.0f && picture.height() > 0.0f) {
            return new float[]{picture.width(), picture.height()};
        }

        // Only the header: decoding a JPEG, which the package guard does not
        // limit, just to size it could allocate gigabytes.
        try (javax.imageio.stream.ImageInputStream input = new javax.imageio.stream.MemoryCacheImageInputStream(
                new java.io.ByteArrayInputStream(picture.bytes()))) {
            java.util.Iterator<javax.imageio.ImageReader> readers = javax.imageio.ImageIO.getImageReaders(input);

            if (!readers.hasNext()) {
                return new float[]{72.0f, 72.0f};
            }

            javax.imageio.ImageReader reader = readers.next();

            try {
                reader.setInput(input, true, true);
                return new float[]{reader.getWidth(0) * 0.75f, reader.getHeight(0) * 0.75f};
            } finally {
                reader.dispose();
            }
        }
    }

    private record PendingTab(
            DocxParagraphStyleResolver.TabType type,
            float position,
            int glyphIndex,
            int pictureIndex,
            float startX,
            String leader,
            DocxRunStyleResolver.ResolvedRunStyle style
    ) {
    }
}
