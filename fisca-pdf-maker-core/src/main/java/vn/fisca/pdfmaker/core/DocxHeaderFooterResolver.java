package vn.fisca.pdfmaker.core;

import org.apache.poi.ooxml.POIXMLDocumentPart;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHeaderFooter;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFSettings;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBody;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHdrFtrRef;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTbl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtBlock;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STHdrFtr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class DocxHeaderFooterResolver {

    static final String PAGE_NUMBER_MARKER = "\uE000";

    private static final String WORD_NAMESPACE =
            "http://schemas.openxmlformats.org/"
                    + "wordprocessingml/2006/main";

    private final XWPFDocument document;
    private final Map<Integer, PageDecoration> resolvedSections =
            new HashMap<>();
    private List<CTSectPr> orderedSections;

    DocxHeaderFooterResolver(XWPFDocument document) {
        this.document = document;
    }

    /**
     * Resolves the header/footer sets of a section.
     *
     * <p>Each of the six header/footer types is inherited independently from
     * the nearest previous section that references it when the section has no
     * reference of that type. titlePg is not inherited.</p>
     */
    PageDecoration resolve(CTSectPr section) {
        int sectionIndex = indexOf(section);

        if (sectionIndex < 0) {
            return resolve(List.of(section));
        }

        return resolvedSections.computeIfAbsent(
                sectionIndex,
                index -> resolve(chainEndingAt(index))
        );
    }

    private PageDecoration resolve(
            List<CTSectPr> chain
    ) {
        List<XWPFHeaderFooterPolicy> policies =
                new ArrayList<>(chain.size());

        for (CTSectPr section : chain) {
            policies.add(new XWPFHeaderFooterPolicy(
                    document,
                    section
            ));
        }

        return new PageDecoration(
                new DecorationSet(
                        lines(header(chain, policies, STHdrFtr.INT_DEFAULT)),
                        lines(footer(chain, policies, STHdrFtr.INT_DEFAULT))
                ),
                new DecorationSet(
                        lines(header(chain, policies, STHdrFtr.INT_FIRST)),
                        lines(footer(chain, policies, STHdrFtr.INT_FIRST))
                ),
                new DecorationSet(
                        lines(header(chain, policies, STHdrFtr.INT_EVEN)),
                        lines(footer(chain, policies, STHdrFtr.INT_EVEN))
                ),
                isTitlePage(chain.get(0))
        );
    }

    /**
     * Returns the section at the given index followed by the sections before
     * it, nearest first.
     */
    private List<CTSectPr> chainEndingAt(int sectionIndex) {
        List<CTSectPr> chain = new ArrayList<>();

        for (int index = sectionIndex; index >= 0; index--) {
            chain.add(orderedSections.get(index));
        }

        return chain;
    }

    /**
     * Sections in document order: w:sectPr of top-level body paragraphs, then
     * the body w:sectPr. This matches how the renderer assigns sections.
     */
    private int indexOf(CTSectPr section) {
        if (orderedSections == null) {
            orderedSections = new ArrayList<>();

            for (XWPFParagraph paragraph
                    : document.getParagraphs()) {
                CTP ctParagraph = paragraph.getCTP();

                if (ctParagraph.isSetPPr()
                        && ctParagraph.getPPr().isSetSectPr()) {
                    orderedSections.add(
                            ctParagraph.getPPr().getSectPr()
                    );
                }
            }

            CTBody body = document.getDocument().getBody();

            if (body.isSetSectPr()) {
                orderedSections.add(body.getSectPr());
            }
        }

        for (int index = 0;
             index < orderedSections.size();
             index++) {
            if (orderedSections.get(index).getDomNode()
                    == section.getDomNode()) {
                return index;
            }
        }

        return -1;
    }

    private XWPFHeaderFooter header(
            List<CTSectPr> chain,
            List<XWPFHeaderFooterPolicy> policies,
            int type
    ) {
        for (int index = 0; index < chain.size(); index++) {
            if (!hasReference(
                    chain.get(index).getHeaderReferenceList(),
                    type
            )) {
                continue;
            }

            XWPFHeaderFooterPolicy policy = policies.get(index);

            return switch (type) {
                case STHdrFtr.INT_FIRST -> policy.getFirstPageHeader();
                case STHdrFtr.INT_EVEN -> policy.getEvenPageHeader();
                default -> policy.getDefaultHeader();
            };
        }

        return null;
    }

    private XWPFHeaderFooter footer(
            List<CTSectPr> chain,
            List<XWPFHeaderFooterPolicy> policies,
            int type
    ) {
        for (int index = 0; index < chain.size(); index++) {
            if (!hasReference(
                    chain.get(index).getFooterReferenceList(),
                    type
            )) {
                continue;
            }

            XWPFHeaderFooterPolicy policy = policies.get(index);

            return switch (type) {
                case STHdrFtr.INT_FIRST -> policy.getFirstPageFooter();
                case STHdrFtr.INT_EVEN -> policy.getEvenPageFooter();
                default -> policy.getDefaultFooter();
            };
        }

        return null;
    }

    /**
     * A reference without w:type is a default reference.
     */
    private static boolean hasReference(
            List<CTHdrFtrRef> references,
            int type
    ) {
        for (CTHdrFtrRef reference : references) {
            STHdrFtr.Enum declaredType = reference.getType();

            int referenceType = declaredType == null
                    ? STHdrFtr.INT_DEFAULT
                    : declaredType.intValue();

            if (referenceType == type) {
                return true;
            }
        }

        return false;
    }

    /**
     * Reads w:evenAndOddHeaders from the settings part.
     *
     * <p>XWPFDocument#getEvenAndOddHeadings only checks element presence and
     * fails when settings.xml is missing, so the flag is parsed here.</p>
     */
    static boolean evenAndOddHeaders(
            XWPFDocument document
    ) throws IOException {
        for (POIXMLDocumentPart.RelationPart relation
                : document.getRelationParts()) {
            POIXMLDocumentPart part =
                    relation.getDocumentPart();

            if (!(part instanceof XWPFSettings settings)) {
                continue;
            }

            try (InputStream input =
                         settings.getPackagePart()
                                 .getInputStream()) {
                Document xml = XMLHelper
                        .newDocumentBuilder()
                        .parse(input);

                NodeList flags =
                        xml.getElementsByTagNameNS(
                                WORD_NAMESPACE,
                                "evenAndOddHeaders"
                        );

                return flags.getLength() > 0
                        && isOn(flags.item(0));
            } catch (SAXException exception) {
                throw new IOException(
                        "Could not read DOCX settings part",
                        exception
                );
            }
        }

        return false;
    }

    private boolean isTitlePage(
            CTSectPr section
    ) {
        NodeList children =
                section.getDomNode().getChildNodes();

        for (int index = 0;
             index < children.getLength();
             index++) {
            Node child = children.item(index);

            if (child instanceof Element
                    && "titlePg".equals(
                    child.getLocalName()
            )) {
                return isOn(child);
            }
        }

        return false;
    }

    /**
     * Evaluates a WordprocessingML on/off element. A missing w:val means on.
     */
    private static boolean isOn(Node node) {
        String value = attribute(node, "val");

        if (value == null) {
            return true;
        }

        String normalized = value
                .trim()
                .toLowerCase(Locale.ROOT);

        return !normalized.equals("0")
                && !normalized.equals("false")
                && !normalized.equals("off");
    }

    private List<DecorationLine> lines(
            XWPFHeaderFooter headerFooter
    ) {
        if (headerFooter == null) {
            return List.of();
        }

        List<DecorationLine> result =
                new ArrayList<>();

        appendBlockLines(
                headerFooter._getHdrFtr(),
                headerFooter,
                result
        );

        return List.copyOf(result);
    }

    private void appendBlockLines(
            XmlObject container,
            XWPFHeaderFooter headerFooter,
            List<DecorationLine> result
    ) {
        List<XmlObject> children =
                new ArrayList<>();

        try (XmlCursor cursor =
                     container.newCursor()) {
            cursor.selectPath("./*");

            while (cursor.toNextSelection()) {
                children.add(cursor.getObject());
            }
        }

        for (XmlObject child : children) {
            if (child instanceof CTP ctParagraph) {
                XWPFParagraph paragraph =
                        new XWPFParagraph(
                                ctParagraph,
                                headerFooter
                        );

                String text =
                        paragraphText(paragraph);

                if (text.isBlank()) {
                    continue;
                }

                result.add(new DecorationLine(
                        text,
                        alignment(
                                paragraph.getAlignment()
                        )
                ));
                continue;
            }

            /*
             * Word's page-number gallery wraps footer paragraphs in a
             * block-level content control, so its content must be visited.
             */
            if (child
                    instanceof CTSdtBlock contentControl
                    && contentControl.isSetSdtContent()) {
                appendBlockLines(
                        contentControl.getSdtContent(),
                        headerFooter,
                        result
                );
                continue;
            }

            if (child instanceof CTTbl table) {
                appendTableLines(
                        table,
                        headerFooter,
                        result
                );
            }
        }
    }

    /**
     * Flattens each table row into one left-aligned decoration line.
     * The grid is not drawn; DocxUnsupportedFeatureDetector reports this.
     */
    private void appendTableLines(
            CTTbl table,
            XWPFHeaderFooter headerFooter,
            List<DecorationLine> result
    ) {
        for (CTRow row : table.getTrList()) {
            StringBuilder rowText =
                    new StringBuilder();

            for (CTTc cell : row.getTcList()) {
                List<DecorationLine> cellLines =
                        new ArrayList<>();

                appendBlockLines(
                        cell,
                        headerFooter,
                        cellLines
                );

                StringBuilder cellText =
                        new StringBuilder();

                for (DecorationLine line : cellLines) {
                    if (!cellText.isEmpty()) {
                        cellText.append(' ');
                    }

                    cellText.append(line.text());
                }

                if (cellText.toString().isBlank()) {
                    continue;
                }

                if (!rowText.isEmpty()) {
                    rowText.append("    ");
                }

                rowText.append(cellText);
            }

            if (rowText.toString().isBlank()) {
                continue;
            }

            result.add(new DecorationLine(
                    rowText.toString(),
                    DecorationAlignment.LEFT
            ));
        }
    }

    private DecorationAlignment alignment(
            ParagraphAlignment alignment
    ) {
        if (alignment == ParagraphAlignment.CENTER) {
            return DecorationAlignment.CENTER;
        }

        if (alignment == ParagraphAlignment.RIGHT) {
            return DecorationAlignment.RIGHT;
        }

        return DecorationAlignment.LEFT;
    }

    private String paragraphText(
            XWPFParagraph paragraph
    ) {
        StringBuilder result =
                new StringBuilder();

        FieldState fieldState =
                new FieldState();

        appendNode(
                paragraph.getCTP().getDomNode(),
                result,
                fieldState
        );

        return result.toString()
                .replace('\u00a0', ' ')
                .replaceAll("[\\r\\n]+", " ")
                .trim();
    }

    private void appendNode(
            Node node,
            StringBuilder result,
            FieldState fieldState
    ) {
        String localName = node.getLocalName();

        if ("fldSimple".equals(localName)) {
            String instruction =
                    attribute(node, "instr");

            if (isPageInstruction(instruction)) {
                result.append(PAGE_NUMBER_MARKER);
                return;
            }

            appendChildren(
                    node,
                    result,
                    fieldState
            );
            return;
        }

        if ("fldChar".equals(localName)) {
            String type =
                    attribute(node, "fldCharType");

            if ("begin".equalsIgnoreCase(type)) {
                fieldState.begin();
            } else if ("separate".equalsIgnoreCase(type)) {
                if (fieldState.separate()) {
                    result.append(PAGE_NUMBER_MARKER);
                }
            } else if ("end".equalsIgnoreCase(type)) {
                fieldState.end();
            }

            return;
        }

        if ("instrText".equals(localName)) {
            if (fieldState.inField()) {
                fieldState.appendInstruction(
                        nodeText(node)
                );
            }

            return;
        }

        if ("t".equals(localName)) {
            if (fieldState.shouldEmitResultText()) {
                result.append(nodeText(node));
            }

            return;
        }

        if ("tab".equals(localName)) {
            if (fieldState.shouldEmitResultText()) {
                result.append("    ");
            }

            return;
        }

        if ("br".equals(localName)) {
            if (fieldState.shouldEmitResultText()) {
                result.append(' ');
            }

            return;
        }

        appendChildren(
                node,
                result,
                fieldState
        );
    }

    private void appendChildren(
            Node node,
            StringBuilder result,
            FieldState fieldState
    ) {
        NodeList children = node.getChildNodes();

        for (int index = 0;
             index < children.getLength();
             index++) {
            appendNode(
                    children.item(index),
                    result,
                    fieldState
            );
        }
    }

    private String nodeText(Node node) {
        StringBuilder result =
                new StringBuilder();

        appendTextNodes(
                node,
                result
        );

        return result.toString();
    }

    private void appendTextNodes(
            Node node,
            StringBuilder result
    ) {
        short nodeType = node.getNodeType();

        if (nodeType == Node.TEXT_NODE
                || nodeType == Node.CDATA_SECTION_NODE) {
            String value = node.getNodeValue();

            if (value != null) {
                result.append(value);
            }

            return;
        }

        NodeList children = node.getChildNodes();

        for (int index = 0;
             index < children.getLength();
             index++) {
            appendTextNodes(
                    children.item(index),
                    result
            );
        }
    }

    private static boolean isPageInstruction(
            String instruction
    ) {
        if (instruction == null) {
            return false;
        }

        String normalized = instruction
                .trim()
                .replaceAll("\\s+", " ")
                .toUpperCase(Locale.ROOT);

        return normalized.equals("PAGE")
                || normalized.startsWith("PAGE ");
    }

    private static String attribute(
            Node node,
            String localName
    ) {
        if (!(node instanceof Element element)) {
            return null;
        }

        String value = element.getAttributeNS(
                WORD_NAMESPACE,
                localName
        );

        if (!value.isEmpty()) {
            return value;
        }

        value = element.getAttribute(
                "w:" + localName
        );

        if (!value.isEmpty()) {
            return value;
        }

        value = element.getAttribute(localName);

        return value.isEmpty()
                ? null
                : value;
    }

    enum DecorationAlignment {
        LEFT,
        CENTER,
        RIGHT
    }

    record DecorationLine(
            String text,
            DecorationAlignment alignment
    ) {
        DecorationLine {
            if (text == null) {
                text = "";
            }

            if (alignment == null) {
                alignment = DecorationAlignment.LEFT;
            }
        }
    }

    record DecorationSet(
            List<DecorationLine> headerLines,
            List<DecorationLine> footerLines
    ) {
        DecorationSet {
            headerLines = headerLines == null
                    ? List.of()
                    : List.copyOf(headerLines);

            footerLines = footerLines == null
                    ? List.of()
                    : List.copyOf(footerLines);
        }

        static DecorationSet empty() {
            return new DecorationSet(
                    List.of(),
                    List.of()
            );
        }
    }

    record PageDecoration(
            DecorationSet defaultPage,
            DecorationSet firstPage,
            DecorationSet evenPage,
            boolean titlePage
    ) {
        PageDecoration {
            if (defaultPage == null) {
                defaultPage = DecorationSet.empty();
            }

            if (firstPage == null) {
                firstPage = DecorationSet.empty();
            }

            if (evenPage == null) {
                evenPage = DecorationSet.empty();
            }
        }

        static PageDecoration empty() {
            return new PageDecoration(
                    DecorationSet.empty(),
                    DecorationSet.empty(),
                    DecorationSet.empty(),
                    false
            );
        }

        /**
         * Selects the header/footer set for a page.
         *
         * @param pageInSection one-based page index inside the section
         * @param pageNumber displayed page number after pgNumType restarts
         * @param evenAndOddHeaders document-level even/odd setting
         * @return decoration set for the page
         */
        DecorationSet forPage(
                int pageInSection,
                int pageNumber,
                boolean evenAndOddHeaders
        ) {
            if (titlePage && pageInSection == 1) {
                return firstPage;
            }

            if (evenAndOddHeaders
                    && pageNumber % 2 == 0) {
                return evenPage;
            }

            return defaultPage;
        }
    }

    private final class FieldState {

        private boolean inField;
        private boolean separated;
        private boolean pageField;
        private final StringBuilder instruction =
                new StringBuilder();

        private void begin() {
            inField = true;
            separated = false;
            pageField = false;
            instruction.setLength(0);
        }

        private void appendInstruction(
                String value
        ) {
            if (value != null) {
                instruction.append(value);
            }
        }

        private boolean separate() {
            if (!inField) {
                return false;
            }

            separated = true;
            pageField = isPageInstruction(
                    instruction.toString()
            );

            return pageField;
        }

        private void end() {
            inField = false;
            separated = false;
            pageField = false;
            instruction.setLength(0);
        }

        private boolean inField() {
            return inField;
        }

        private boolean shouldEmitResultText() {
            if (!inField) {
                return true;
            }

            return separated && !pageField;
        }
    }
}