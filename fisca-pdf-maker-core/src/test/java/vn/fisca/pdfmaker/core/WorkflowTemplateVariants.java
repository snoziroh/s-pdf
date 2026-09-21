package vn.fisca.pdfmaker.core;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The two documents workflow-module converts besides the plain template,
 * built the way its {@code DocxTemplateHighlighter}/{@code XlsxTemplateHighlighter}
 * (yellow placeholders for the creation preview) and
 * {@code DocxTemplateRenderer}/{@code XlsxTemplateRenderer} (values filled in,
 * the document that gets signed) build them.
 *
 * <p>workflow-module edits DOCX through docx4j; this copy edits the same
 * parts (body, headers, footers) through DOM with the same run splitting and
 * text replacement, so only serialization details differ. Differences kept on
 * purpose: only {@code w:t} counts as text (docx4j also counts
 * {@code w:instrText}/{@code w:delText}), and runs are not merged before
 * filling (workflow's {@code RunNormalizer} merges runs of identical format,
 * which does not change what is drawn).</p>
 */
final class WorkflowTemplateVariants {

    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final Pattern DOCX_STORY = Pattern.compile("word/(document|header\\d*|footer\\d*)\\.xml");

    /** {@code w:rPr} children that come after {@code w:highlight} in the schema sequence. */
    private static final Set<String> AFTER_HIGHLIGHT = Set.of("u", "effect", "bdr", "shd", "fitText", "vertAlign",
            "rtl", "cs", "em", "lang", "eastAsianLayout", "specVanish", "oMath", "rPrChange");

    private WorkflowTemplateVariants() {
    }

    static boolean isDocx(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).endsWith(".docx");
    }

    /** Distinct placeholder codes in reading order of the parts workflow-module edits. */
    static List<String> codes(byte[] document, String fileName) throws IOException {
        Set<String> codes = new LinkedHashSet<>();

        if (isDocx(fileName)) {
            transformDocx(document, paragraph -> PlaceholderBoxes.TOKEN
                    .matcher(concatenate(texts(paragraph, true)))
                    .results().forEach(token -> codes.add(token.group(1))));
        } else {
            forEachStringCell(document, cell -> PlaceholderBoxes.TOKEN
                    .matcher(cell.getRichStringCellValue().getString())
                    .results().forEach(token -> codes.add(token.group(1))));
        }

        return List.copyOf(codes);
    }

    /** Yellow placeholders, as for the preview shown while creating a template. */
    static byte[] highlight(byte[] document, String fileName) throws IOException {
        return isDocx(fileName)
                ? transformDocx(document, WorkflowTemplateVariants::highlightParagraph)
                : highlightXlsx(document);
    }

    /** Placeholders replaced by values, as for the runtime preview that gets signed. */
    static byte[] fill(byte[] document, String fileName, Map<String, String> values) throws IOException {
        return isDocx(fileName)
                ? transformDocx(document, paragraph -> fillParagraph(paragraph, values))
                : fillXlsx(document, values);
    }

    /**
     * Plausible Vietnamese values by code name: short numbers for date
     * parts, long names and addresses elsewhere so filled lines wrap as they
     * do in production.
     */
    static Map<String, String> sampleValues(Collection<String> codes) {
        Map<String, String> values = new LinkedHashMap<>();

        for (String code : codes) {
            String name = code.toLowerCase(Locale.ROOT);
            values.put(code, switch (name) {
                case "ngay" -> "15";
                case "thang" -> "08";
                case "nam" -> "2026";
                default -> sampleValue(name);
            });
        }

        return values;
    }

    private static String sampleValue(String name) {
        if (name.contains("mst") || name.contains("ma_so_thue")) {
            return "0101234567-001";
        }
        if (name.contains("cccd") || name.contains("cmnd")) {
            return "001203004567";
        }
        if (name.contains("so_tien") || name.contains("gia")) {
            return "12.500.000";
        }
        if (name.contains("ma_") || name.startsWith("so_")) {
            return "HĐ-2026/0815/FCA";
        }
        if (name.contains("dia_chi")) {
            return "Số 17 ngõ 68 đường Cầu Giấy, phường Quan Hoa, quận Cầu Giấy, thành phố Hà Nội";
        }
        if (name.contains("chuc_vu")) {
            return "Giám đốc";
        }
        if (name.contains("khach_hang") || name.contains("cong_ty") || name.contains("don_vi")) {
            return "Công ty Cổ phần Đầu tư và Phát triển Thương mại Quốc tế Hà Nội";
        }
        if (name.contains("ten") || name.contains("nguoi")) {
            return "Nguyễn Thị Hồng Nhung";
        }
        if (name.contains("dich_vu")) {
            return "Chứng thư số FPT-CA dành cho tổ chức, thời hạn 3 năm";
        }
        if (name.contains("ghi_chu")) {
            return "Không";
        }
        return "Giá trị mẫu Đức Hòa";
    }

    // --- DOCX -------------------------------------------------------------------------------

    private record TextRef(Element run, Element text, int start, int end) {
    }

    private static byte[] transformDocx(byte[] docx, Consumer<Element> paragraphs) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(docx));
             ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                byte[] content = in.readAllBytes();

                if (DOCX_STORY.matcher(entry.getName()).matches()) {
                    Document xml = parse(content);
                    NodeList found = xml.getElementsByTagNameNS(W, "p");
                    List<Element> list = new ArrayList<>(found.getLength());

                    for (int index = 0; index < found.getLength(); index++) {
                        list.add((Element) found.item(index));
                    }

                    list.forEach(paragraphs);
                    content = serialize(xml);
                }

                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(content);
                out.closeEntry();
            }
        } catch (IOException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IOException("Cannot edit DOCX", exception);
        }

        return bytes.toByteArray();
    }

    /**
     * Text of a paragraph, not of paragraphs nested in it (text boxes are
     * visited as paragraphs of their own). {@code runChildrenOnly} is how the
     * highlighter looks (a {@code w:t} directly in a run); the renderer takes
     * every {@code w:t} below the paragraph.
     */
    private static List<TextRef> texts(Element paragraph, boolean runChildrenOnly) {
        List<TextRef> refs = new ArrayList<>();
        collect(paragraph, paragraph, null, runChildrenOnly, refs, new int[1]);
        return refs;
    }

    private static void collect(Element node, Element paragraph, Element run, boolean runChildrenOnly,
                                List<TextRef> refs, int[] cursor) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element element)) {
                continue;
            }

            if (!W.equals(element.getNamespaceURI())) {
                if (!runChildrenOnly) {
                    collect(element, paragraph, run, false, refs, cursor);
                }
                continue;
            }

            switch (element.getLocalName()) {
                case "p" -> {
                    // Nested paragraphs are handled on their own.
                }
                case "r" -> collect(element, paragraph, element, runChildrenOnly, refs, cursor);
                case "t" -> {
                    String value = element.getTextContent();

                    if (run != null && !value.isEmpty() && (!runChildrenOnly || element.getParentNode() == run)) {
                        refs.add(new TextRef(run, element, cursor[0], cursor[0] + value.length()));
                        cursor[0] += value.length();
                    }
                }
                default -> {
                    if (!runChildrenOnly || run == null) {
                        collect(element, paragraph, run, runChildrenOnly, refs, cursor);
                    }
                }
            }
        }
    }

    private static String concatenate(List<TextRef> refs) {
        StringBuilder text = new StringBuilder();
        refs.forEach(ref -> text.append(ref.text().getTextContent()));
        return text.toString();
    }

    private static void highlightParagraph(Element paragraph) {
        List<MatchResult> tokens = PlaceholderBoxes.TOKEN.matcher(concatenate(texts(paragraph, true)))
                .results().toList();

        // Splitting keeps every character, so token offsets stay valid; refs are re-read after each split.
        for (MatchResult token : tokens) {
            for (TextRef target; (target = target(texts(paragraph, true), token)) != null; ) {
                split(target, token.start(), token.end());
            }
        }
    }

    private static TextRef target(List<TextRef> refs, MatchResult token) {
        return refs.stream()
                .filter(ref -> token.start() < ref.end() && token.end() > ref.start() && !hasHighlight(ref.run()))
                .findFirst().orElse(null);
    }

    private static void split(TextRef ref, int start, int end) {
        String value = ref.text().getTextContent();
        int from = Math.max(start, ref.start()) - ref.start();
        int to = Math.min(end, ref.end()) - ref.start();
        Element run = ref.run();
        Element properties = child(run, "rPr");
        List<Node> leading = new ArrayList<>();
        List<Node> trailing = new ArrayList<>();
        boolean after = false;

        for (Node child = run.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child == ref.text()) {
                after = true;
            } else if (child instanceof Element && child != properties) {
                (after ? trailing : leading).add(child);
            }
        }

        Document xml = run.getOwnerDocument();
        List<Element> replacement = new ArrayList<>(3);

        if (from > 0) {
            leading.add(text(xml, value.substring(0, from)));
        }
        if (!leading.isEmpty()) {
            replacement.add(run(xml, properties, false, leading));
        }

        replacement.add(run(xml, properties, true, List.of(text(xml, value.substring(from, to)))));

        if (to < value.length()) {
            trailing.add(0, text(xml, value.substring(to)));
        }
        if (!trailing.isEmpty()) {
            replacement.add(run(xml, properties, false, trailing));
        }

        Node parent = run.getParentNode();
        replacement.forEach(newRun -> parent.insertBefore(newRun, run));
        parent.removeChild(run);
    }

    private static Element run(Document xml, Element properties, boolean highlighted, List<Node> content) {
        Element run = xml.createElementNS(W, "w:r");
        Element copy = properties == null ? null : (Element) properties.cloneNode(true);

        if (highlighted) {
            if (copy == null) {
                copy = xml.createElementNS(W, "w:rPr");
            }

            Element highlight = xml.createElementNS(W, "w:highlight");
            highlight.setAttributeNS(W, "w:val", "yellow");
            Node before = null;

            for (Node child = copy.getFirstChild(); child != null && before == null; child = child.getNextSibling()) {
                if (child instanceof Element element && AFTER_HIGHLIGHT.contains(element.getLocalName())) {
                    before = child;
                }
            }

            copy.insertBefore(highlight, before);
        }

        if (copy != null) {
            run.appendChild(copy);
        }

        content.forEach(run::appendChild);
        return run;
    }

    private static Element text(Document xml, String value) {
        Element text = xml.createElementNS(W, "w:t");
        text.setTextContent(value);
        preserveSpace(text, value);
        return text;
    }

    private static void preserveSpace(Element text, String value) {
        if (!value.isEmpty() && (Character.isWhitespace(value.charAt(0))
                || Character.isWhitespace(value.charAt(value.length() - 1)))) {
            text.setAttributeNS(XMLConstants.XML_NS_URI, "xml:space", "preserve");
        } else {
            text.removeAttributeNS(XMLConstants.XML_NS_URI, "space");
        }
    }

    private static boolean hasHighlight(Element run) {
        Element properties = child(run, "rPr");
        return properties != null && child(properties, "highlight") != null;
    }

    private static Element child(Element parent, String localName) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && W.equals(element.getNamespaceURI())
                    && localName.equals(element.getLocalName())) {
                return element;
            }
        }
        return null;
    }

    /** Replaces tokens last to first so earlier offsets stay valid, like {@code DocxTemplateRenderer}. */
    private static void fillParagraph(Element paragraph, Map<String, String> values) {
        List<MatchResult> tokens = PlaceholderBoxes.TOKEN.matcher(concatenate(texts(paragraph, false)))
                .results().toList();

        for (int index = tokens.size() - 1; index >= 0; index--) {
            MatchResult token = tokens.get(index);
            String value = value(values, token.group(1));
            List<TextRef> segments = texts(paragraph, false).stream()
                    .filter(ref -> token.start() < ref.end() && token.end() > ref.start())
                    .toList();
            TextRef first = segments.getFirst();
            TextRef last = segments.getLast();
            String prefix = first.text().getTextContent().substring(0, token.start() - first.start());
            String suffix = last.text().getTextContent().substring(token.end() - last.start());

            if (first == last) {
                setText(first.text(), prefix + value + suffix);
                continue;
            }

            setText(first.text(), prefix + value);
            segments.subList(1, segments.size() - 1).forEach(middle -> setText(middle.text(), ""));
            setText(last.text(), suffix);
        }
    }

    private static void setText(Element text, String value) {
        text.setTextContent(value);
        preserveSpace(text, value);
    }

    private static String value(Map<String, String> values, String code) {
        String value = values.get(code);

        if (value == null) {
            throw new IllegalArgumentException("Missing render value for variable: " + code);
        }

        return value;
    }

    private static Document parse(byte[] xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        document.setXmlStandalone(true);
        return document;
    }

    private static byte[] serialize(Document xml) throws Exception {
        Transformer transformer = TransformerFactory.newInstance().newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        transformer.transform(new DOMSource(xml), new StreamResult(bytes));
        return bytes.toByteArray();
    }

    // --- XLSX -------------------------------------------------------------------------------

    private interface CellVisitor {
        void visit(Cell cell) throws IOException;
    }

    private static void forEachStringCell(byte[] xlsx, CellVisitor visitor) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            visitStringCells(workbook, visitor);
        }
    }

    private static void visitStringCells(XSSFWorkbook workbook, CellVisitor visitor) throws IOException {
        for (Sheet sheet : workbook) {
            for (Row row : sheet) {
                for (Cell cell : row) {
                    if (cell.getCellType() == CellType.STRING) {
                        visitor.visit(cell);
                    }
                }
            }
        }
    }

    /** Every string cell holding a placeholder keeps its style but is filled solid yellow. */
    private static byte[] highlightXlsx(byte[] xlsx) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsx));
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            Map<Short, CellStyle> styles = new HashMap<>();

            visitStringCells(workbook, cell -> {
                if (!PlaceholderBoxes.TOKEN.matcher(cell.getRichStringCellValue().getString()).find()) {
                    return;
                }

                CellStyle source = cell.getCellStyle();
                cell.setCellStyle(styles.computeIfAbsent(source.getIndex(), ignored -> {
                    CellStyle style = workbook.createCellStyle();
                    style.cloneStyleFrom(source);
                    style.setFillForegroundColor(IndexedColors.YELLOW.getIndex());
                    style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                    return style;
                }));
            });

            workbook.write(bytes);
            return bytes.toByteArray();
        }
    }

    /** {@code setCellValue} with the replaced text: style and merges stay, rich text runs do not. */
    private static byte[] fillXlsx(byte[] xlsx, Map<String, String> values) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsx));
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            visitStringCells(workbook, cell -> {
                String original = cell.getRichStringCellValue().getString();
                String filled = PlaceholderBoxes.TOKEN.matcher(original)
                        .replaceAll(token -> Matcher.quoteReplacement(
                                value(values, token.group(1))));

                if (!filled.equals(original)) {
                    cell.setCellValue(filled);
                }
            });

            workbook.write(bytes);
            return bytes.toByteArray();
        }
    }
}
