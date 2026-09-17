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

    record Token(Kind kind, String text) {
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
            tokens.addFirst(new Token(Kind.BREAK, null));
            tokens.add(new Token(Kind.BREAK, null));
        }

        return tokens;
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
