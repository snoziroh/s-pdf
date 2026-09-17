package vn.fisca.pdfmaker.importer.markup;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.parser.Parser;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.exception.ImportException;
import vn.fisca.pdfmaker.importer.spi.DocumentImporter;
import vn.fisca.pdfmaker.importer.spi.ImportRequest;
import vn.fisca.pdfmaker.model.document.DocumentNodePath;
import vn.fisca.pdfmaker.model.document.FlowDocument;
import vn.fisca.pdfmaker.model.document.ResolvedDocument;
import vn.fisca.pdfmaker.model.document.SectionNode;
import vn.fisca.pdfmaker.model.document.block.ParagraphNode;
import vn.fisca.pdfmaker.model.document.inline.InlineNode;
import vn.fisca.pdfmaker.model.document.inline.LineBreakNode;
import vn.fisca.pdfmaker.model.geometry.PageSpec;
import vn.fisca.pdfmaker.model.style.ComputedStyle;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontStyle;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Imports HTML, XHTML and canonical Fisca XML into a resolved flow document.
 *
 * <p>The importer performs no network requests and preserves no jsoup objects
 * beyond the import boundary.</p>
 */
public final class MarkupDocumentImporter
        implements DocumentImporter {

    private static final Set<DocumentFormat> SUPPORTED_FORMATS =
            Set.of(
                    DocumentFormat.HTML,
                    DocumentFormat.XHTML,
                    DocumentFormat.XML
            );

    private final PageSpec defaultPageSpec;
    private final ComputedStyle defaultStyle;

    /**
     * Creates a markup importer.
     *
     * @param defaultPageSpec page specification used when markup does not
     *                        provide a supported page declaration
     * @param defaultStyle root computed style
     */
    public MarkupDocumentImporter(
            PageSpec defaultPageSpec,
            ComputedStyle defaultStyle
    ) {
        this.defaultPageSpec =
                Objects.requireNonNull(
                        defaultPageSpec,
                        "defaultPageSpec must not be null"
                );

        this.defaultStyle =
                Objects.requireNonNull(
                        defaultStyle,
                        "defaultStyle must not be null"
                );
    }

    @Override
    public Set<DocumentFormat> supportedFormats() {
        return SUPPORTED_FORMATS;
    }

    @Override
    public ResolvedDocument importDocument(
            ImportRequest request
    ) throws ImportException {
        Objects.requireNonNull(
                request,
                "request must not be null"
        );

        if (!SUPPORTED_FORMATS.contains(
                request.format()
        )) {
            throw new ImportException(
                    "Markup importer does not support format "
                            + request.format()
            );
        }

        Document parsed =
                parse(request);

        Element contentRoot =
                contentRoot(
                        parsed,
                        request.format()
                );

        List<ImportedParagraph> importedParagraphs =
                importParagraphs(contentRoot);

        List<ParagraphNode> paragraphs =
                importedParagraphs.stream()
                        .map(ImportedParagraph::paragraph)
                        .toList();

        FlowDocument flowDocument =
                FlowDocument.of(
                        new SectionNode(
                                defaultPageSpec,
                                new ArrayList<>(paragraphs)
                        )
                );

        return new ResolvedDocument(
                flowDocument,
                createStyleMap(importedParagraphs)
        );
    }

    private static Document parse(
            ImportRequest request
    ) throws ImportException {
        Parser parser =
                request.format() == DocumentFormat.HTML
                        ? Parser.htmlParser()
                        : Parser.xmlParser();

        try {
            return Jsoup.parse(
                    new ByteArrayInputStream(
                            request.content()
                    ),
                    null,
                    "",
                    parser
            );
        } catch (IOException exception) {
            throw new ImportException(
                    "Unable to parse markup document",
                    exception
            );
        } catch (RuntimeException exception) {
            throw new ImportException(
                    "Invalid markup document",
                    exception
            );
        }
    }

    private static Element contentRoot(
            Document document,
            DocumentFormat format
    ) throws ImportException {
        if (format == DocumentFormat.HTML) {
            Element body = document.body();

            if (body == null) {
                throw new ImportException(
                        "HTML document has no body"
                );
            }

            return body;
        }

        Element root =
                document.children()
                        .first();

        if (root == null) {
            throw new ImportException(
                    "Markup document has no root element"
            );
        }

        if (format == DocumentFormat.XML
                && !"document".equals(
                normalizedTag(root)
        )) {
            throw new ImportException(
                    "Canonical XML root element must be <document>"
            );
        }

        if (format == DocumentFormat.XHTML
                && !"html".equals(
                normalizedTag(root)
        )) {
            throw new ImportException(
                    "XHTML root element must be <html>"
            );
        }

        if (format == DocumentFormat.XHTML) {
            Element body =
                    root.selectFirst("body");

            if (body == null) {
                throw new ImportException(
                        "XHTML document has no body"
                );
            }

            return body;
        }

        Element section =
                root.selectFirst("section");

        return section == null
                ? root
                : section;
    }

    private List<ImportedParagraph> importParagraphs(
            Element contentRoot
    ) {
        List<Element> paragraphElements =
                contentRoot.select(
                        "p, h1, h2, h3, h4, h5, h6, pre, blockquote"
                );

        List<ImportedParagraph> output =
                new ArrayList<>();

        if (paragraphElements.isEmpty()) {
            ImportedParagraph paragraph =
                    importParagraph(contentRoot);

            if (!paragraph.paragraph()
                    .inlines()
                    .isEmpty()) {
                output.add(paragraph);
            }
        } else {
            for (Element element
                    : paragraphElements) {
                output.add(
                        importParagraph(element)
                );
            }
        }

        if (output.isEmpty()) {
            output.add(
                    new ImportedParagraph(
                            ParagraphNode.empty(),
                            List.of()
                    )
            );
        }

        return List.copyOf(output);
    }

    private ImportedParagraph importParagraph(
            Element element
    ) {
        List<InlineNode> inlines =
                new ArrayList<>();

        List<ComputedStyle> inlineStyles =
                new ArrayList<>();

        boolean preserveWhitespace =
                "pre".equals(
                        normalizedTag(element)
                );

        appendChildren(
                element,
                defaultStyle,
                preserveWhitespace,
                inlines,
                inlineStyles
        );

        trimBoundaryWhitespace(
                inlines,
                inlineStyles
        );

        return new ImportedParagraph(
                new ParagraphNode(inlines),
                inlineStyles
        );
    }

    private void appendChildren(
            Element parent,
            ComputedStyle inheritedStyle,
            boolean preserveWhitespace,
            List<InlineNode> output,
            List<ComputedStyle> styles
    ) {
        for (Node child : parent.childNodes()) {
            if (child instanceof
                    org.jsoup.nodes.TextNode textNode) {
                appendText(
                        textNode.getWholeText(),
                        inheritedStyle,
                        preserveWhitespace,
                        output,
                        styles
                );

                continue;
            }

            if (!(child instanceof Element element)) {
                continue;
            }

            String tag = normalizedTag(element);

            if ("br".equals(tag)) {
                output.add(
                        LineBreakNode.INSTANCE
                );

                styles.add(inheritedStyle);
                continue;
            }

            ComputedStyle childStyle =
                    resolveSemanticStyle(
                            inheritedStyle,
                            tag
                    );

            appendChildren(
                    element,
                    childStyle,
                    preserveWhitespace,
                    output,
                    styles
            );
        }
    }

    private static void appendText(
            String source,
            ComputedStyle style,
            boolean preserveWhitespace,
            List<InlineNode> output,
            List<ComputedStyle> styles
    ) {
        String text =
                preserveWhitespace
                        ? source
                        : source.replaceAll(
                        "\\s+",
                        " "
                );

        if (text.isEmpty()) {
            return;
        }

        output.add(
                new vn.fisca.pdfmaker.model.document.inline.TextNode(
                        text
                )
        );

        styles.add(style);
    }

    private static void trimBoundaryWhitespace(
            List<InlineNode> inlines,
            List<ComputedStyle> styles
    ) {
        if (inlines.isEmpty()) {
            return;
        }

        trimFirstText(inlines, styles);
        trimLastText(inlines, styles);
    }

    private static void trimFirstText(
            List<InlineNode> inlines,
            List<ComputedStyle> styles
    ) {
        if (!(inlines.getFirst()
                instanceof
                vn.fisca.pdfmaker.model.document.inline.TextNode textNode)) {
            return;
        }

        String trimmed =
                textNode.text()
                        .stripLeading();

        replaceOrRemoveText(
                0,
                trimmed,
                inlines,
                styles
        );
    }

    private static void trimLastText(
            List<InlineNode> inlines,
            List<ComputedStyle> styles
    ) {
        if (inlines.isEmpty()) {
            return;
        }

        int lastIndex =
                inlines.size() - 1;

        if (!(inlines.get(lastIndex)
                instanceof
                vn.fisca.pdfmaker.model.document.inline.TextNode textNode)) {
            return;
        }

        String trimmed =
                textNode.text()
                        .stripTrailing();

        replaceOrRemoveText(
                lastIndex,
                trimmed,
                inlines,
                styles
        );
    }

    private static void replaceOrRemoveText(
            int index,
            String text,
            List<InlineNode> inlines,
            List<ComputedStyle> styles
    ) {
        if (text.isEmpty()) {
            inlines.remove(index);
            styles.remove(index);
            return;
        }

        inlines.set(
                index,
                new vn.fisca.pdfmaker.model.document.inline.TextNode(
                        text
                )
        );
    }

    private static ComputedStyle resolveSemanticStyle(
            ComputedStyle inherited,
            String tag
    ) {
        return switch (tag) {
            case "strong", "b" ->
                    withFont(
                            inherited,
                            FontWeight.BOLD,
                            inherited.fontStyle()
                                    .slant()
                    );

            case "em", "i" ->
                    withFont(
                            inherited,
                            inherited.fontStyle()
                                    .weight(),
                            FontSlant.ITALIC
                    );

            default -> inherited;
        };
    }

    private static ComputedStyle withFont(
            ComputedStyle style,
            FontWeight weight,
            FontSlant slant
    ) {
        FontStyle inherited =
                style.fontStyle();

        FontStyle fontStyle =
                new FontStyle(
                        inherited.fontFamilies(),
                        inherited.fontSize(),
                        weight,
                        slant,
                        inherited.decorations(),
                        inherited.color()
                );

        return new ComputedStyle(
                fontStyle,
                style.paragraphStyle(),
                style.boxStyle(),
                style.tableStyle(),
                style.cellStyle()
        );
    }

    private Map<DocumentNodePath, ComputedStyle>
    createStyleMap(
            List<ImportedParagraph> paragraphs
    ) {
        Map<DocumentNodePath, ComputedStyle> styles =
                new LinkedHashMap<>();

        DocumentNodePath root =
                DocumentNodePath.root();

        DocumentNodePath section =
                root.child(0);

        styles.put(root, defaultStyle);
        styles.put(section, defaultStyle);

        for (int blockIndex = 0;
             blockIndex < paragraphs.size();
             blockIndex++) {
            ImportedParagraph paragraph =
                    paragraphs.get(blockIndex);

            DocumentNodePath paragraphPath =
                    section.child(blockIndex);

            styles.put(
                    paragraphPath,
                    defaultStyle
            );

            for (int inlineIndex = 0;
                 inlineIndex
                         < paragraph.inlineStyles()
                         .size();
                 inlineIndex++) {
                styles.put(
                        paragraphPath.child(
                                inlineIndex
                        ),
                        paragraph.inlineStyles()
                                .get(inlineIndex)
                );
            }
        }

        return styles;
    }

    private static String normalizedTag(
            Element element
    ) {
        String tag =
                element.tagName()
                        .toLowerCase(Locale.ROOT);

        int separator =
                tag.indexOf(':');

        return separator < 0
                ? tag
                : tag.substring(separator + 1);
    }

    private record ImportedParagraph(
            ParagraphNode paragraph,
            List<ComputedStyle> inlineStyles
    ) {

        private ImportedParagraph {
            Objects.requireNonNull(
                    paragraph,
                    "paragraph must not be null"
            );

            Objects.requireNonNull(
                    inlineStyles,
                    "inlineStyles must not be null"
            );

            if (paragraph.inlines().size()
                    != inlineStyles.size()) {
                throw new IllegalArgumentException(
                        "Every inline must have a computed style"
                );
            }

            inlineStyles =
                    List.copyOf(inlineStyles);
        }
    }
}