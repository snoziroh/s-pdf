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

    enum Kind { TEXT, TAB, BREAK, ROWS }

    /**
     * One piece of a bookmark's content. A {@link Kind#ROWS} token carries
     * the table rows of a bookmark spanning whole table cells.
     */
    record Token(Kind kind, String text, TableRows rows) {

        Token(Kind kind, String text) {
            this(kind, text, null);
        }
    }

    /**
     * Rows {@code first} to {@code last} (inclusive, counting the
     * {@code w:tr} children of {@code table}) that a REF field pastes as a
     * table of their own.
     */
    record TableRows(Element table, int first, int last) {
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
     * surrounding text is kept apart, as Word inserts whole paragraphs; a
     * bookmark spanning table cells is a single {@link Kind#ROWS} token.
     */
    static List<Token> content(Node anyNode, String name) {
        Element start = findStart(anyNode.getOwnerDocument() == null ? anyNode : anyNode.getOwnerDocument(), name);

        if (start == null) {
            return null;
        }

        String id = DocxStyles.attr(start, "id");
        TableRows rows = tableRows(start, id, anyNode);

        if (rows != null) {
            return List.of(new Token(Kind.ROWS, null, rows));
        }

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
            tokens.addFirst(new Token(Kind.BREAK, null));
            tokens.add(new Token(Kind.BREAK, null));
        }

        return tokens;
    }

    /**
     * The rows a bookmark spanning whole table cells covers, or {@code null}
     * for any other bookmark.
     *
     * <p>Word does not paste such a bookmark as text: it inserts a table
     * holding every row the bookmark touches, cells outside the bookmark
     * included, laid out on the source table's grid with its outer borders.
     * {@code HD-CA.docx} bookmarks only the amount cell of its "Tổng cộng"
     * row, and Word's PDF repeats the whole row, "Tổng cộng" at x=275.9 and
     * the amount at x=486.1 exactly as in the source table, between double
     * borders that add 1.5pt above and below. A field inside the bookmarked
     * table itself falls back to text, which keeps a pasted copy from pasting
     * itself again.</p>
     */
    private static TableRows tableRows(Element start, String id, Node field) {
        if (!(start.getParentNode() instanceof Element row)
                || !isW(row, "tr")
                || !(row.getParentNode() instanceof Element table)
                || !isW(table, "tbl")
                || id == null) {
            return null;
        }

        Element end = null;

        for (Node node = next(start, true); node != null; node = next(node, true)) {
            if (node instanceof Element element && isW(element, "bookmarkEnd")
                    && id.equals(DocxStyles.attr(element, "id"))) {
                end = element;
                break;
            }
        }

        Node endInTable = end;

        while (endInTable != null && endInTable.getParentNode() != table) {
            endInTable = endInTable.getParentNode();
        }

        if (endInTable == null) {
            return null;
        }

        int index = -1;
        int first = -1;
        int last = -1;

        for (Node child = table.getFirstChild(); child != null; child = child.getNextSibling()) {
            boolean isRow = child instanceof Element element && isW(element, "tr");

            if (isRow) {
                index++;
            }

            if (child == row) {
                first = index;
            }

            if (child == endInTable) {
                last = index;
                break;
            }
        }

        if (first < 0 || last < first) {
            return null;
        }

        for (Node node = field; node != null; node = node.getParentNode()) {
            if (node == table) {
                return null;
            }
        }

        return new TableRows(table, first, last);
    }

    private static boolean isW(Element element, String localName) {
        return DocxStyles.W.equals(element.getNamespaceURI()) && localName.equals(element.getLocalName());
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
