package vn.fisca.pdfmaker.core;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Evaluates REF fields: the text between a bookmark's start and end, as Word
 * shows it when it updates the field. Visible text and tabs are kept, other
 * fields contribute their results, and paragraph ends become line breaks.
 */
final class DocxBookmarks {

    /** Switches that change the result into something other than the bookmarked text. */
    private static final Set<String> UNSUPPORTED_SWITCHES = Set.of("\\N", "\\R", "\\W", "\\P", "\\F", "\\D");

    private DocxBookmarks() {
    }

    enum Kind { TEXT, TAB, BREAK }

    /**
     * One piece of a bookmark's content. {@code space} is extra height the
     * line ending at a {@link Kind#BREAK} takes, which carries the borders of
     * a bookmark spanning whole table cells.
     */
    record Token(Kind kind, String text, float space) {

        Token(Kind kind, String text) {
            this(kind, text, 0.0f);
        }
    }

    /**
     * Returns the bookmark name a field instruction references, or
     * {@code null} when the instruction is not a REF field this class can
     * evaluate.
     */
    static String referencedBookmark(String instruction) {
        if (instruction == null) {
            return null;
        }

        String[] parts = instruction.trim().split("\\s+");

        if (parts.length < 2 || !"REF".equals(parts[0].toUpperCase(Locale.ROOT))) {
            return null;
        }

        for (int index = 2; index < parts.length; index++) {
            if (UNSUPPORTED_SWITCHES.contains(parts[index].toUpperCase(Locale.ROOT))) {
                return null;
            }
        }

        String name = parts[1];
        return name.startsWith("\\") ? null : name.replace("\"", "");
    }

    /**
     * Collects the content of the named bookmark in the document containing
     * {@code anyNode}, or {@code null} when the bookmark does not exist.
     * Content spanning paragraphs starts and ends with a line break so the
     * surrounding text is kept apart, as Word inserts whole paragraphs.
     */
    static List<Token> content(Node anyNode, String name) {
        Element start = findStart(anyNode.getOwnerDocument() == null ? anyNode : anyNode.getOwnerDocument(), name);

        if (start == null) {
            return null;
        }

        String id = DocxStyles.attr(start, "id");
        List<Token> tokens = new ArrayList<>();
        boolean spansParagraphs = false;
        int fieldDepth = 0;
        boolean inInstruction = false;
        Node node = next(start, true);

        while (node != null) {
            RenderBudget.checkpoint();

            if (node instanceof Element element && DocxStyles.W.equals(element.getNamespaceURI())) {
                String local = element.getLocalName();

                if ("bookmarkEnd".equals(local) && id != null && id.equals(DocxStyles.attr(element, "id"))) {
                    break;
                }

                switch (local) {
                    case "del", "moveFrom", "instrText", "delText", "pPr", "rPr", "tblPr", "trPr", "tcPr" -> {
                        node = next(node, false);
                        continue;
                    }
                    case "fldChar" -> {
                        String type = DocxStyles.attr(element, "fldCharType");

                        if ("begin".equals(type)) {
                            fieldDepth++;
                            inInstruction = true;
                        } else if ("separate".equals(type)) {
                            inInstruction = false;
                        } else if ("end".equals(type) && fieldDepth > 0) {
                            fieldDepth--;
                            inInstruction = false;
                        }
                    }
                    case "t" -> {
                        if (!inInstruction) {
                            tokens.add(new Token(Kind.TEXT, DocxStyles.text(element)));
                        }
                    }
                    case "tab" -> {
                        if (!inInstruction && "r".equals(element.getParentNode().getLocalName())) {
                            tokens.add(new Token(Kind.TAB, null));
                        }
                    }
                    case "br", "cr" -> tokens.add(new Token(Kind.BREAK, null));
                    case "p" -> {
                        if (!tokens.isEmpty() && tokens.getLast().kind() != Kind.BREAK) {
                            tokens.add(new Token(Kind.BREAK, null));
                        }

                        spansParagraphs = true;
                    }
                    default -> {
                    }
                }
            }

            node = next(node, true);
        }

        while (!tokens.isEmpty() && tokens.getLast().kind() == Kind.BREAK) {
            tokens.removeLast();
        }

        if (spansParagraphs && !tokens.isEmpty()) {
            float[] borders = tableBorders(start);
            tokens.addFirst(new Token(Kind.BREAK, null, borders[0]));
            tokens.add(new Token(Kind.BREAK, null, borders[1]));
        }

        return tokens;
    }

    /**
     * Height the top and bottom borders add when the bookmark spans whole
     * table cells, in points.
     *
     * <p>Word does not paste such a bookmark as text: it inserts a one-cell
     * table, which breaks the paragraph around it and adds the table's own
     * outer top and bottom borders to the height. Measured by exporting
     * {@code DOCX-TPL-005} through Word four times with the table's borders
     * changed: no borders reproduced this library's own spacing exactly,
     * {@code single sz=4} added 0.5pt per side, {@code double sz=4} added
     * 1.5pt and {@code double sz=24} added 9pt — so a double border counts
     * three times its width, every other style once.</p>
     *
     * <p>Returns two zeroes for a bookmark that does not span cells, which is
     * every bookmark sitting inside a paragraph.</p>
     */
    private static float[] tableBorders(Element start) {
        Node parent = start.getParentNode();

        if (!(parent instanceof Element row)
                || !DocxStyles.W.equals(row.getNamespaceURI())
                || !"tr".equals(row.getLocalName())) {
            return new float[]{0.0f, 0.0f};
        }

        Element borders = null;

        for (Node node = row.getParentNode();
             node instanceof Element element;
             node = element.getParentNode()) {
            if (DocxStyles.W.equals(element.getNamespaceURI())
                    && "tbl".equals(element.getLocalName())) {
                borders = DocxStyles.child(
                        DocxStyles.child(element, "tblPr"), "tblBorders"
                );
                break;
            }
        }

        return new float[]{
                borderHeight(DocxStyles.child(borders, "top")),
                borderHeight(DocxStyles.child(borders, "bottom"))
        };
    }

    /** Height of one border, in points; a double border is three lines. */
    private static float borderHeight(Element border) {
        String style = DocxStyles.attr(border, "val");

        if (border == null
                || style == null
                || "none".equals(style)
                || "nil".equals(style)) {
            return 0.0f;
        }

        String eighths = DocxStyles.attr(border, "sz");

        if (eighths == null) {
            return 0.0f;
        }

        try {
            float width = Integer.parseInt(eighths.trim()) / 8.0f;

            return "double".equals(style) ? width * 3.0f : width;
        } catch (NumberFormatException malformed) {
            return 0.0f;
        }
    }

    private static Element findStart(Node node, String name) {
        for (Node current = node; current != null; current = next(current, true)) {
            if (current instanceof Element element
                    && DocxStyles.W.equals(element.getNamespaceURI())
                    && "bookmarkStart".equals(element.getLocalName())
                    && name.equalsIgnoreCase(DocxStyles.attr(element, "name"))) {
                return element;
            }
        }

        return null;
    }

    /** The next node in document order, optionally descending into {@code node}. */
    private static Node next(Node node, boolean descend) {
        if (descend && node.getFirstChild() != null) {
            return node.getFirstChild();
        }

        for (Node current = node; current != null; current = current.getParentNode()) {
            if (current.getNextSibling() != null) {
                return current.getNextSibling();
            }
        }

        return null;
    }
}
