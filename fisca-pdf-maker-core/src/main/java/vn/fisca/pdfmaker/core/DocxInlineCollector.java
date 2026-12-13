package vn.fisca.pdfmaker.core;

import org.apache.poi.ooxml.POIXMLDocumentPart;
import org.apache.poi.xwpf.usermodel.IBody;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFPictureData;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Collects the inline content of a paragraph in reading order.
 *
 * <p>Deleted and moved-away revisions are omitted, inserted ones kept.
 * Hyperlinks, smart tags, custom XML and inline content controls are
 * transparent. PAGE and NUMPAGES fields become dynamic items; the result
 * text of other fields is shown.</p>
 */
final class DocxInlineCollector {

    private static final String DRAWING =
            "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing";

    private static final String DRAWINGML =
            "http://schemas.openxmlformats.org/drawingml/2006/main";

    private static final String RELATIONSHIPS =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

    private static final String VML = "urn:schemas-microsoft-com:vml";

    private final DocxRunStyleResolver runStyles;

    DocxInlineCollector(DocxRunStyleResolver runStyles) {
        this.runStyles = runStyles;
    }

    List<Inline> collect(XWPFParagraph paragraph, String tableStyleId) {
        Walker walker = new Walker(paragraph, tableStyleId);
        walker.children(paragraph.getCTP().getDomNode());
        return walker.items;
    }

    sealed interface Inline permits Text, Tab, Break, Picture, Anchor, Field, CheckBox, TableRows {
    }

    record Text(String text, DocxRunStyleResolver.ResolvedRunStyle style) implements Inline {
    }

    record Tab(DocxRunStyleResolver.ResolvedRunStyle style) implements Inline {
    }

    record Break(boolean page, DocxRunStyleResolver.ResolvedRunStyle style, boolean column)
            implements Inline {

        Break(boolean page, DocxRunStyleResolver.ResolvedRunStyle style) {
            this(page, style, false);
        }
    }

    /** Table rows a REF field pastes between the lines of its paragraph. */
    record TableRows(DocxBookmarks.TableRows rows) implements Inline {
    }

    record Picture(DocxPicture picture, DocxRunStyleResolver.ResolvedRunStyle style) implements Inline {
    }

    record Anchor(DocxAnchor anchor) implements Inline {
    }

    record Field(boolean totalPages, DocxRunStyleResolver.ResolvedRunStyle style) implements Inline {
    }

    /** A legacy FORMCHECKBOX form field. */
    record CheckBox(boolean checked, DocxRunStyleResolver.ResolvedRunStyle style) implements Inline {
    }

    /**
     * Picture bytes with the drawing extent in points; a non-positive extent
     * means the natural image size should be used.
     *
     * <p>An inline shape or group has no bytes: it fills its slot in the line
     * like a picture of the frame's size and draws {@code shapes}, each
     * positioned inside the frame by its {@code dx}/{@code dy}.</p>
     */
    record DocxPicture(byte[] bytes, String fileName, float width, float height, List<DocxAnchor> shapes) {

        DocxPicture(byte[] bytes, String fileName, float width, float height) {
            this(bytes, fileName, width, height, null);
        }
    }

    /**
     * Position of a floating picture along one axis.
     *
     * @param relativeFrom OOXML frame name such as page, margin or paragraph
     * @param align alignment inside the frame, or {@code null} for an offset
     * @param offset offset in points from the start of the frame
     */
    record AnchorPosition(String relativeFrom, String align, float offset) {
    }

    /**
     * A floating picture or shape; exactly one of {@code picture} and
     * {@code shape} is set.
     *
     * <p>The anchor positions place the drawing frame, whose size is
     * {@code frameWidth} by {@code frameHeight}; the picture or shape itself
     * sits {@code dx} right of and {@code dy} below the frame's top-left
     * corner. The two coincide unless the frame holds a group, whose members
     * each become an anchor of their own.</p>
     *
     * @param owner body the anchoring paragraph belongs to, needed to lay out
     *              text box content against the right document part
     */
    record DocxAnchor(
            DocxPicture picture,
            DocxShapeReader.DocxShape shape,
            AnchorPosition horizontal,
            AnchorPosition vertical,
            boolean behindText,
            float rotation,
            long zOrder,
            float frameWidth,
            float frameHeight,
            float dx,
            float dy,
            IBody owner
    ) {

        /** A floating picture or shape that fills its frame. */
        DocxAnchor(
                DocxPicture picture,
                DocxShapeReader.DocxShape shape,
                AnchorPosition horizontal,
                AnchorPosition vertical,
                boolean behindText,
                float rotation,
                long zOrder
        ) {
            this(picture, shape, horizontal, vertical, behindText, rotation, zOrder,
                    0.0f, 0.0f, 0.0f, 0.0f, null);
        }
    }

    private final class Walker {

        private final XWPFParagraph paragraph;
        private final String tableStyleId;
        private final List<Inline> items = new ArrayList<>();
        private final Deque<FieldFrame> fields = new ArrayDeque<>();

        private Walker(XWPFParagraph paragraph, String tableStyleId) {
            this.paragraph = paragraph;
            this.tableStyleId = tableStyleId;
        }

        private void children(Node parent) {
            NodeList nodes = parent.getChildNodes();

            for (int index = 0; index < nodes.getLength(); index++) {
                if (nodes.item(index) instanceof Element element) {
                    node(element);
                }
            }
        }

        private void node(Element element) {
            if (!DocxStyles.W.equals(element.getNamespaceURI())) {
                return;
            }

            switch (element.getLocalName()) {
                case "pPr", "del", "moveFrom", "rPr" -> {
                }
                case "r" -> run(element);
                case "fldSimple" -> simpleField(element);
                default -> children(element);
            }
        }

        private void simpleField(Element element) {
            Boolean totalPages = dynamicField(DocxStyles.attr(element, "instr"));

            if (totalPages == null) {
                List<DocxBookmarks.Token> reference = reference(DocxStyles.attr(element, "instr"));

                if (reference == null) {
                    children(element);
                } else if (visible()) {
                    addReference(reference, runStyles.resolve(paragraph, DocxStyles.child(element, "r"), tableStyleId));
                }

                return;
            }

            if (visible()) {
                Element firstRun = DocxStyles.child(element, "r");
                items.add(new Field(
                        totalPages,
                        runStyles.resolve(paragraph, firstRun, tableStyleId)
                ));
            }
        }

        private void run(Element run) {
            DocxRunStyleResolver.ResolvedRunStyle style =
                    runStyles.resolve(paragraph, run, tableStyleId);
            NodeList nodes = run.getChildNodes();

            for (int index = 0; index < nodes.getLength(); index++) {
                if (!(nodes.item(index) instanceof Element child)) {
                    continue;
                }

                String name = child.getLocalName();

                if ("fldChar".equals(name)) {
                    fieldCharacter(child, style);
                    continue;
                }

                if ("instrText".equals(name)) {
                    if (!fields.isEmpty() && !fields.peek().separated) {
                        fields.peek().instruction.append(DocxStyles.text(child));
                    }

                    continue;
                }

                if (!visible() || style.hidden()) {
                    continue;
                }

                switch (name) {
                    case "t" -> text(lineFeedsAsSpaces(DocxStyles.text(child)), style);
                    case "tab", "ptab" -> items.add(new Tab(style));
                    case "br" -> lineBreak(child, style);
                    case "cr" -> items.add(new Break(false, style));
                    case "noBreakHyphen" -> text("-", style);
                    case "sym" -> symbol(child, style);
                    case "drawing" -> drawing(child, style);
                    case "pict" -> vml(child, style);
                    case "AlternateContent" -> alternateContent(child, style);
                    default -> {
                    }
                }
            }
        }

        /**
         * A page or column break inside a table cell is ignored altogether:
         * hd-hkd.docx opens a shaded header cell with {@code w:br
         * w:type="page"}, and Word's PDF shows neither a new page nor an empty
         * line there.
         */
        private void lineBreak(Element element, DocxRunStyleResolver.ResolvedRunStyle style) {
            String type = DocxStyles.attr(element, "type");
            boolean page = "page".equals(type) || "column".equals(type);

            if (page && insideTableCell()) {
                return;
            }

            items.add(new Break(page, style, "column".equals(type)));
        }

        private boolean insideTableCell() {
            for (Node node = paragraph.getCTP().getDomNode().getParentNode(); node != null;
                 node = node.getParentNode()) {
                if (DocxStyles.W.equals(node.getNamespaceURI()) && "tc".equals(node.getLocalName())) {
                    return true;
                }

                if (DocxStyles.W.equals(node.getNamespaceURI())
                        && ("body".equals(node.getLocalName()) || "txbxContent".equals(node.getLocalName()))) {
                    return false;
                }
            }

            return paragraph.getBody() instanceof org.apache.poi.xwpf.usermodel.XWPFTableCell;
        }

        /** Reads the drawing or VML branch of markup-compatibility content. */
        private void alternateContent(Element alternateContent, DocxRunStyleResolver.ResolvedRunStyle style) {
            if (!DocxShapeReader.MARKUP_COMPATIBILITY.equals(alternateContent.getNamespaceURI())) {
                return;
            }

            Element branch = DocxShapeReader.alternative(alternateContent);

            if (branch == null) {
                return;
            }

            for (Node node = branch.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element element && DocxStyles.W.equals(element.getNamespaceURI())) {
                    switch (element.getLocalName()) {
                        case "drawing" -> drawing(element, style);
                        case "pict" -> vml(element, style);
                        default -> {
                        }
                    }
                }
            }
        }

        /**
         * Word draws a line feed inside {@code w:t} (and a CR LF pair) as one
         * space: workflow-module writes multi-line runtime values straight
         * into {@code w:t}, and Word's PDF of "Alpha" LF "Beta" reads "Alpha
         * Beta". Dropping it as a control character glued the lines together.
         */
        private static String lineFeedsAsSpaces(String value) {
            return value.indexOf('\n') < 0 && value.indexOf('\r') < 0
                    ? value
                    : value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
        }

        private void text(String raw, DocxRunStyleResolver.ResolvedRunStyle style) {
            var legacy = vn.fisca.font.vietnamese.VietnameseLegacyFont.detect(style.fontFamily());

            if (legacy.isPresent()) {
                // .VnTime / VNI-Times text is stored as the bytes the old font draws; draw it as Unicode instead.
                raw = legacy.get().toUnicode(raw);
                style = style.withFontFamily(legacy.get().unicodeFamily());
            }

            String value = joinCombiningPrefix(raw);

            if (value.isEmpty()) {
                return;
            }

            if (style.caps()) {
                items.add(new Text(value.toUpperCase(Locale.ROOT), style));
                return;
            }

            if (!style.smallCaps()) {
                items.add(new Text(value, style));
                return;
            }

            DocxRunStyleResolver.ResolvedRunStyle small = new DocxRunStyleResolver.ResolvedRunStyle(
                    style.bold(), style.italic(), style.fontSize() * 0.8f,
                    style.red(), style.green(), style.blue(), style.fontFamily(),
                    style.underline(), style.strike(), style.doubleStrike(),
                    false, false, false, style.verticalAlign(), style.highlight(),
                    style.characterSpacing(), style.position(), style.glyphFallback()
            );
            StringBuilder segment = new StringBuilder();
            boolean lower = false;

            for (int offset = 0; offset < value.length(); ) {
                int codePoint = value.codePointAt(offset);
                boolean isLower = Character.isLowerCase(codePoint);

                if (!segment.isEmpty() && isLower != lower) {
                    items.add(new Text(segment.toString().toUpperCase(Locale.ROOT), lower ? small : style));
                    segment.setLength(0);
                }

                lower = isLower;
                segment.appendCodePoint(codePoint);
                offset += Character.charCount(codePoint);
            }

            if (!segment.isEmpty()) {
                items.add(new Text(segment.toString().toUpperCase(Locale.ROOT), lower ? small : style));
            }
        }

        /**
         * Moves the combining marks that open a run onto the text before
         * them and returns what is left. Word may split a run anywhere, so a
         * decomposed letter can straddle two runs; composing one run at a
         * time would strand the mark on its own and leave the letter
         * decomposed in the PDF.
         */
        private String joinCombiningPrefix(String value) {
            int marks = 0;

            while (marks < value.length() && isCombining(value.codePointAt(marks))) {
                marks += Character.charCount(value.codePointAt(marks));
            }

            if (marks == 0 || items.isEmpty() || !(items.getLast() instanceof Text previous)) {
                return value;
            }

            items.set(items.size() - 1,
                    new Text(previous.text() + value.substring(0, marks), previous.style()));
            return value.substring(marks);
        }

        private boolean isCombining(int codePoint) {
            return switch (Character.getType(codePoint)) {
                case Character.NON_SPACING_MARK,
                     Character.COMBINING_SPACING_MARK,
                     Character.ENCLOSING_MARK -> true;
                default -> false;
            };
        }

        private void symbol(Element symbol, DocxRunStyleResolver.ResolvedRunStyle style) {
            String value = DocxStyles.attr(symbol, "char");

            if (value == null) {
                return;
            }

            try {
                int codePoint = Integer.parseInt(value.trim(), 16);

                if (Character.isValidCodePoint(codePoint)) {
                    text(DocxNumbering.symbol(DocxStyles.attr(symbol, "font"), codePoint), style);
                }
            } catch (NumberFormatException ignored) {
                // Invalid symbols are not shown.
            }
        }

        private void fieldCharacter(Element element, DocxRunStyleResolver.ResolvedRunStyle style) {
            String type = DocxStyles.attr(element, "fldCharType");

            if ("begin".equals(type)) {
                Boolean checked = checkBoxState(element);

                if (checked != null && visible() && !style.hidden()) {
                    items.add(new CheckBox(checked, style));
                }

                fields.push(new FieldFrame());
            } else if ("separate".equals(type) && !fields.isEmpty()) {
                FieldFrame field = fields.peek();
                field.separated = true;
                Boolean totalPages = dynamicField(field.instruction.toString());

                if (totalPages != null) {
                    field.dynamic = true;
                    fields.pop();

                    if (visible() && !style.hidden()) {
                        items.add(new Field(totalPages, style));
                    }

                    fields.push(field);
                } else {
                    List<DocxBookmarks.Token> reference = reference(field.instruction.toString());

                    if (reference != null) {
                        // The bookmarked text replaces the stored result, which may be stale or empty.
                        field.dynamic = true;
                        fields.pop();

                        if (visible() && !style.hidden()) {
                            addReference(reference, style);
                        }

                        fields.push(field);
                    }
                }
            } else if ("end".equals(type) && !fields.isEmpty()) {
                FieldFrame field = fields.pop();

                /*
                 * A field without w:separate has no stored result, and Word
                 * computes it when it lays the page out: the footer of
                 * Huong_dan….docx is "Trang " + PAGE with begin, instrText
                 * and end only, and Word's PDF numbers every page.
                 */
                if (!field.separated && visible() && !style.hidden()) {
                    Boolean totalPages = dynamicField(field.instruction.toString());
                    List<DocxBookmarks.Token> reference = totalPages == null
                            ? reference(field.instruction.toString())
                            : null;

                    if (totalPages != null) {
                        items.add(new Field(totalPages, style));
                    } else if (reference != null) {
                        addReference(reference, style);
                    }
                }
            }
        }

        /**
         * Returns the state of a FORMCHECKBOX declared in w:ffData, or
         * {@code null} when the field is not a check box. w:checked wins
         * over w:default.
         */
        private Boolean checkBoxState(Element fieldCharacter) {
            Element checkBox = DocxStyles.child(DocxStyles.child(fieldCharacter, "ffData"), "checkBox");

            if (checkBox == null) {
                return null;
            }

            Element checked = DocxStyles.child(checkBox, "checked");

            if (checked != null) {
                return DocxStyles.onOff(checked, true);
            }

            return DocxStyles.onOff(DocxStyles.child(checkBox, "default"), false);
        }

        private List<DocxBookmarks.Token> reference(String instruction) {
            String bookmark = DocxBookmarks.referencedBookmark(instruction);
            return bookmark == null ? null : DocxBookmarks.content(paragraph.getCTP().getDomNode(), bookmark);
        }

        private void addReference(List<DocxBookmarks.Token> tokens, DocxRunStyleResolver.ResolvedRunStyle style) {
            for (DocxBookmarks.Token token : tokens) {
                switch (token.kind()) {
                    case TEXT -> text(token.text(), style);
                    case TAB -> items.add(new Tab(style));
                    case BREAK -> items.add(new Break(false, style));
                    case ROWS -> items.add(new TableRows(token.rows()));
                }
            }
        }

        private boolean visible() {
            for (FieldFrame field : fields) {
                if (!field.separated || field.dynamic) {
                    return false;
                }
            }

            return true;
        }

        private void drawing(Element drawing, DocxRunStyleResolver.ResolvedRunStyle style) {
            Element inline = drawingChild(drawing, "inline");
            Element anchor = drawingChild(drawing, "anchor");
            Element frame = anchor != null ? anchor : inline;

            if (frame == null) {
                return;
            }

            Element extent = drawingChild(frame, "extent");
            float frameWidth = extent == null ? 0.0f : emu(extent.getAttribute("cx"));
            float frameHeight = extent == null ? 0.0f : emu(extent.getAttribute("cy"));
            List<DocxShapeReader.Part> parts = DocxShapeReader.parts(frame, frameWidth, frameHeight);

            if (!parts.isEmpty()) {
                if (anchor != null) {
                    shapes(anchor, parts, frameWidth, frameHeight);
                    return;
                }

                if (parts.size() == 1 && parts.getFirst().picture() != null) {
                    DocxPicture filled = picture(parts.getFirst().picture(), frameWidth, frameHeight);

                    if (filled != null) {
                        items.add(new Picture(filled, style));
                    }

                    return;
                }

                /*
                 * An inline shape or group keeps its slot in the text flow
                 * like a picture of the frame's size: the check boxes of
                 * CSG_HĐ_2026_v2.docx are inline groups holding one 9.4pt
                 * square each.
                 */
                List<DocxAnchor> members = inlineShapes(parts, frameWidth, frameHeight);

                if (!members.isEmpty() && frameWidth > 0.0f && frameHeight > 0.0f) {
                    items.add(new Picture(new DocxPicture(null, null, frameWidth, frameHeight, members), style));
                }

                return;
            }

            DocxPicture picture = picture(frame);

            if (picture == null) {
                return;
            }

            if (anchor == null) {
                items.add(new Picture(picture, style));
                return;
            }

            items.add(new Anchor(new DocxAnchor(
                    picture,
                    null,
                    position(anchor, "positionH"),
                    position(anchor, "positionV"),
                    behindText(anchor),
                    rotation(frame),
                    relativeHeight(anchor),
                    frameWidth,
                    frameHeight,
                    0.0f,
                    0.0f,
                    paragraph.getBody()
            )));
        }

        /** Turns each drawable member of a frame into its own floating anchor. */
        private void shapes(
                Element anchor,
                List<DocxShapeReader.Part> parts,
                float frameWidth,
                float frameHeight
        ) {
            AnchorPosition horizontal = position(anchor, "positionH");
            AnchorPosition vertical = position(anchor, "positionV");
            boolean behindText = behindText(anchor);
            long zOrder = relativeHeight(anchor);

            for (DocxShapeReader.Part part : parts) {
                DocxPicture picture = part.picture() == null
                        ? null
                        : picture(part.picture(), part.width(), part.height());

                if (part.shape() == null && picture == null) {
                    continue;
                }

                items.add(new Anchor(new DocxAnchor(
                        picture,
                        part.shape(),
                        horizontal,
                        vertical,
                        behindText,
                        part.rotation(),
                        zOrder,
                        frameWidth,
                        frameHeight,
                        part.dx(),
                        part.dy(),
                        paragraph.getBody()
                )));
            }
        }

        /** The drawable members of an inline frame, placed relative to the frame's top-left corner. */
        private List<DocxAnchor> inlineShapes(List<DocxShapeReader.Part> parts, float frameWidth, float frameHeight) {
            List<DocxAnchor> members = new ArrayList<>();
            AnchorPosition origin = new AnchorPosition("inline", null, 0.0f);

            for (DocxShapeReader.Part part : parts) {
                DocxPicture picture = part.picture() == null
                        ? null
                        : picture(part.picture(), part.width(), part.height());

                if (part.shape() == null && picture == null) {
                    continue;
                }

                members.add(new DocxAnchor(picture, part.shape(), origin, origin, false, part.rotation(), 0L,
                        frameWidth, frameHeight, part.dx(), part.dy(), paragraph.getBody()));
            }

            return members;
        }

        private boolean behindText(Element anchor) {
            String behind = anchor.getAttribute("behindDoc");
            return "1".equals(behind) || "true".equalsIgnoreCase(behind);
        }

        /**
         * Reads VML pictures (v:shape with v:imagedata), the form Word uses
         * for picture watermarks. Absolutely positioned shapes float; others
         * flow inline. Shapes without an image are skipped and reported by
         * the unsupported feature detector.
         */
        private void vml(Element pict, DocxRunStyleResolver.ResolvedRunStyle style) {
            vmlShapes(pict);
            NodeList shapes = pict.getElementsByTagNameNS(VML, "shape");

            for (int index = 0; index < shapes.getLength(); index++) {
                Element shape = (Element) shapes.item(index);
                NodeList images = shape.getElementsByTagNameNS(VML, "imagedata");

                if (images.getLength() == 0) {
                    continue;
                }

                Element image = (Element) images.item(0);
                String relationId = image.getAttributeNS(RELATIONSHIPS, "id");
                POIXMLDocumentPart part = paragraph.getPart();

                if (relationId.isEmpty() || part == null
                        || !(part.getRelationById(relationId) instanceof XWPFPictureData data)) {
                    continue;
                }

                VmlStyle css = VmlStyle.parse(shape.getAttribute("style"));
                DocxPicture picture = new DocxPicture(
                        data.getData(),
                        data.getFileName() == null ? "image" : data.getFileName(),
                        css.length("width"),
                        css.length("height")
                );

                if (!"absolute".equals(css.value("position"))) {
                    items.add(new Picture(picture, style));
                    continue;
                }

                items.add(new Anchor(new DocxAnchor(
                        picture,
                        null,
                        new AnchorPosition(
                                vmlFrame(css.value("mso-position-horizontal-relative"), "column"),
                                vmlAlign(css.value("mso-position-horizontal")),
                                css.length("margin-left") + css.length("left")
                        ),
                        new AnchorPosition(
                                vmlFrame(css.value("mso-position-vertical-relative"), "paragraph"),
                                vmlAlign(css.value("mso-position-vertical")),
                                css.length("margin-top") + css.length("top")
                        ),
                        css.number("z-index") < 0.0f,
                        css.rotation(),
                        (long) css.number("z-index")
                )));
            }
        }

        /**
         * Reads absolutely positioned VML lines, rectangles and ovals, the
         * legacy form of simple shapes such as the rule under a heading.
         */
        private void vmlShapes(Element pict) {
            for (Node node = pict.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (!(node instanceof Element element) || !DocxShapeReader.isVmlShape(element)) {
                    continue;
                }

                VmlStyle css = VmlStyle.parse(element.getAttribute("style"));
                float[] origin = new float[2];
                DocxShapeReader.DocxShape shape = DocxShapeReader.vmlShape(element, css, origin);

                if (shape == null || !"absolute".equals(css.value("position"))) {
                    continue;
                }

                items.add(new Anchor(new DocxAnchor(
                        null,
                        shape,
                        new AnchorPosition(
                                vmlFrame(css.value("mso-position-horizontal-relative"), "column"),
                                vmlAlign(css.value("mso-position-horizontal")),
                                css.length("margin-left") + css.length("left") + origin[0]
                        ),
                        new AnchorPosition(
                                vmlFrame(css.value("mso-position-vertical-relative"), "paragraph"),
                                vmlAlign(css.value("mso-position-vertical")),
                                css.length("margin-top") + css.length("top") + origin[1]
                        ),
                        css.number("z-index") < 0.0f,
                        css.rotation(),
                        (long) css.number("z-index")
                )));
            }
        }

        private long relativeHeight(Element anchor) {
            try {
                String value = anchor.getAttribute("relativeHeight");
                return value.isEmpty() ? 0L : Long.parseLong(value.trim());
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }

        private float rotation(Element frame) {
            NodeList transforms = frame.getElementsByTagNameNS(DRAWINGML, "xfrm");

            if (transforms.getLength() == 0) {
                return 0.0f;
            }

            try {
                String rot = ((Element) transforms.item(0)).getAttribute("rot");
                return rot.isEmpty() ? 0.0f : Long.parseLong(rot.trim()) / 60_000.0f;
            } catch (NumberFormatException ignored) {
                return 0.0f;
            }
        }

        private DocxPicture picture(Element frame) {
            if (frame == null) {
                return null;
            }

            Element extent = drawingChild(frame, "extent");

            return picture(
                    frame,
                    extent == null ? 0.0f : emu(extent.getAttribute("cx")),
                    extent == null ? 0.0f : emu(extent.getAttribute("cy"))
            );
        }

        /** The image of the first {@code a:blip} inside an element, at the given size. */
        private DocxPicture picture(Element container, float width, float height) {
            NodeList blips = container.getElementsByTagNameNS(DRAWINGML, "blip");

            if (blips.getLength() == 0) {
                return null;
            }

            String relationId = ((Element) blips.item(0)).getAttributeNS(RELATIONSHIPS, "embed");
            POIXMLDocumentPart part = paragraph.getPart();

            if (relationId.isEmpty() || part == null) {
                return null;
            }

            if (!(part.getRelationById(relationId) instanceof XWPFPictureData data)) {
                return null;
            }

            return new DocxPicture(
                    data.getData(),
                    data.getFileName() == null ? "image" : data.getFileName(),
                    width,
                    height
            );
        }

        private AnchorPosition position(Element anchor, String name) {
            Element position = drawingChild(anchor, name);

            if (position == null) {
                return new AnchorPosition("margin", null, 0.0f);
            }

            Element align = drawingChild(position, "align");
            Element offset = drawingChild(position, "posOffset");

            return new AnchorPosition(
                    position.getAttribute("relativeFrom"),
                    align == null ? null : DocxStyles.text(align).trim(),
                    offset == null ? 0.0f : emu(DocxStyles.text(offset))
            );
        }
    }

    private static Element drawingChild(Node parent, String localName) {
        if (parent == null) {
            return null;
        }

        NodeList nodes = parent.getChildNodes();

        for (int index = 0; index < nodes.getLength(); index++) {
            if (nodes.item(index) instanceof Element element
                    && localName.equals(element.getLocalName())
                    && DRAWING.equals(element.getNamespaceURI())) {
                return element;
            }
        }

        return null;
    }

    /**
     * Returns {@code false} for PAGE, {@code true} for NUMPAGES and
     * {@code null} for any other field instruction.
     */
    private static Boolean dynamicField(String instruction) {
        if (instruction == null) {
            return null;
        }

        String normalized = instruction.trim().toUpperCase(Locale.ROOT);
        String name = normalized.split("\\s+", 2)[0];

        return switch (name) {
            case "PAGE" -> false;
            case "NUMPAGES" -> true;
            default -> null;
        };
    }

    private static String vmlAlign(String align) {
        return align == null || "absolute".equals(align) ? null : align;
    }

    /** Maps a VML position frame to its DrawingML name; "text" is the column or paragraph. */
    private static String vmlFrame(String relative, String textFrame) {
        if (relative == null) {
            return textFrame;
        }

        return switch (relative) {
            case "page" -> "page";
            case "margin" -> "margin";
            case "left-margin-area" -> "leftMargin";
            case "right-margin-area" -> "rightMargin";
            case "top-margin-area" -> "topMargin";
            case "bottom-margin-area" -> "bottomMargin";
            case "line" -> "line";
            default -> textFrame;
        };
    }

    /** The CSS-like style attribute of a VML shape. */
    record VmlStyle(java.util.Map<String, String> properties) {

        static VmlStyle parse(String style) {
            java.util.Map<String, String> properties = new java.util.HashMap<>();

            if (style != null) {
                for (String declaration : style.split(";")) {
                    int colon = declaration.indexOf(':');

                    if (colon > 0) {
                        properties.put(
                                declaration.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                                declaration.substring(colon + 1).trim()
                        );
                    }
                }
            }

            return new VmlStyle(properties);
        }

        String value(String name) {
            String value = properties.get(name);
            return value == null || value.isEmpty() ? null : value;
        }

        float number(String name) {
            try {
                String value = value(name);
                return value == null ? 0.0f : Float.parseFloat(value);
            } catch (NumberFormatException ignored) {
                return 0.0f;
            }
        }

        /** A length in points; a bare number is in pixels (0.75pt). */
        float length(String name) {
            String value = value(name);

            if (value == null) {
                return 0.0f;
            }

            value = value.toLowerCase(Locale.ROOT);
            int split = value.length();

            while (split > 0 && Character.isLetter(value.charAt(split - 1))) {
                split--;
            }

            try {
                float amount = Float.parseFloat(value.substring(0, split));

                return switch (value.substring(split)) {
                    case "pt" -> amount;
                    case "in" -> amount * 72.0f;
                    case "cm" -> amount * 72.0f / 2.54f;
                    case "mm" -> amount * 72.0f / 25.4f;
                    case "pc" -> amount * 12.0f;
                    case "emu" -> amount / 12_700.0f;
                    default -> amount * 0.75f;
                };
            } catch (NumberFormatException ignored) {
                return 0.0f;
            }
        }

        /** Clockwise rotation in degrees; the "fd" suffix means 1/65536 degree. */
        float rotation() {
            String value = value("rotation");

            if (value == null) {
                return 0.0f;
            }

            try {
                return value.endsWith("fd")
                        ? Float.parseFloat(value.substring(0, value.length() - 2)) / 65_536.0f
                        : Float.parseFloat(value);
            } catch (NumberFormatException ignored) {
                return 0.0f;
            }
        }
    }

    private static float emu(String value) {
        if (value == null || value.isBlank()) {
            return 0.0f;
        }

        try {
            return Long.parseLong(value.trim()) / 12_700.0f;
        } catch (NumberFormatException ignored) {
            return 0.0f;
        }
    }

    private static final class FieldFrame {
        private final StringBuilder instruction = new StringBuilder();
        private boolean separated;
        private boolean dynamic;
    }
}
