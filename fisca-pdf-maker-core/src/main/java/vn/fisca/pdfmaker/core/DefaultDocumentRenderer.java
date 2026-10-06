package vn.fisca.pdfmaker.core;

import vn.fisca.pdf.backend.PdfBackend;
import vn.fisca.pdf.backend.PdfDocumentHandle;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFSDT;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBody;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtBlock;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.OutputFormat;
import vn.fisca.pdfmaker.api.RenderMetadata;
import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;
import vn.fisca.pdfmaker.api.exception.DocumentSecurityException;
import vn.fisca.pdfmaker.api.exception.FiscaPdfMakerException;
import vn.fisca.pdfmaker.api.exception.RenderException;
import vn.fisca.pdfmaker.api.exception.RenderLimitExceededException;
import vn.fisca.pdfmaker.api.exception.RenderTimeoutException;
import vn.fisca.pdfmaker.api.exception.UnsupportedFormatException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Default in-process implementation of the public document renderer.
 *
 * <p>DOCX, XLSX and PPTX inputs are supported. Every format produces PDF through
 * this single entry point. Most callers should obtain an instance through
 * {@link FiscaPdfMaker}.</p>
 *
 * <p>Failures are reported as {@link UnsupportedFormatException} for input
 * that is not DOCX/XLSX/PPTX, {@code DocumentSecurityException} for packages
 * exceeding ZIP/XML limits, {@code ImportException} for damaged packages and
 * {@link RenderException} when PDF generation fails. A result is returned only
 * for a complete PDF.</p>
 */
public final class DefaultDocumentRenderer implements DocumentRenderer {

    static final String MISSING_GLYPH_WARNING_CODE =
            "DOCX_MISSING_GLYPHS_REPLACED";
    static final String FONT_SUBSTITUTED_WARNING_CODE =
            "DOCX_FONT_SUBSTITUTED";
    static final String METRIC_COMPATIBLE_FONT_WARNING_CODE =
            "DOCX_METRIC_COMPATIBLE_FONT_SUBSTITUTED";

    private static final DocxPageComposer.DocxSection DEFAULT_SECTION =
            new DocxPageComposer.DocxSection(
                    595.35f,
                    841.95f,
                    56.7f,
                    56.7f,
                    56.7f,
                    56.7f,
                    36.0f,
                    36.0f,
                    DocxHeaderFooterResolver
                            .PageDecoration
                            .empty(),
                    null,
                    false,
                    List.of()
            );

    private static final int PDF_TRAILER_SEARCH_BYTES = 1_024;

    private final FontLibrary fonts;
    private final PdfBackend backend;
    private final OoxmlFormatDetector formatDetector;
    private final OoxmlPackageGuard.Limits packageLimits;

    /**
     * Creates a backward-compatible renderer using one font face.
     *
     * <p>This constructor keeps CODE-01 callers working. Callers that need
     * bold and italic output should use {@link NotoSansFontSet}.</p>
     *
     * @param fontPath path to an embeddable font
     * @throws IOException when the font cannot be read
     */
    public DefaultDocumentRenderer(Path fontPath)
            throws IOException {
        this(Files.readAllBytes(Objects.requireNonNull(
                fontPath,
                "fontPath must not be null"
        )));
    }

    /**
     * Creates a backward-compatible renderer using one font face.
     *
     * @param fontBytes embeddable font bytes
     */
    public DefaultDocumentRenderer(byte[] fontBytes) {
        this(NotoSansFontSet.regularOnly(fontBytes));
    }

    /**
     * Creates a renderer with regular, bold, italic and bold-italic faces.
     *
     * @param fontSet Noto Sans font set
     */
    public DefaultDocumentRenderer(NotoSansFontSet fontSet) {
        this(fontSet, OoxmlPackageGuard.DEFAULT_LIMITS);
    }

    DefaultDocumentRenderer(
            NotoSansFontSet fontSet,
            OoxmlPackageGuard.Limits packageLimits
    ) {
        this(
                FontLibrary.fixed(Objects.requireNonNull(
                        fontSet,
                        "fontSet must not be null"
                )),
                packageLimits
        );
    }

    DefaultDocumentRenderer(
            FontLibrary fonts,
            OoxmlPackageGuard.Limits packageLimits
    ) {
        this(fonts,packageLimits,PdfBackendFactory.createDefault());
    }

    DefaultDocumentRenderer(FontLibrary fonts, OoxmlPackageGuard.Limits packageLimits, PdfBackend backend) {
        this.backend = Objects.requireNonNull(backend, "backend");
        this.fonts = Objects.requireNonNull(
                fonts,
                "fonts must not be null"
        );
        this.formatDetector = new OoxmlFormatDetector();
        this.packageLimits = Objects.requireNonNull(
                packageLimits,
                "packageLimits must not be null"
        );
    }

    /**
     * {@inheritDoc}
     *
     * <p>Limits and the timeout in {@link RenderRequest#options()} are
     * enforced during rendering: exceeding the timeout throws
     * {@link RenderTimeoutException}, exceeding a size limit throws
     * {@link RenderLimitExceededException}. Interrupting the calling thread
     * stops the render with a {@link RenderException} and keeps the thread's
     * interrupt status.</p>
     */
    @Override
    public RenderResult render(RenderRequest request)
            throws FiscaPdfMakerException {
        Objects.requireNonNull(
                request,
                "request must not be null"
        );

        RenderBudget budget = RenderBudget.of(request.options());

        try {
            return budget.run(() -> renderWithinBudget(request));
        } catch (FiscaPdfMakerException | RuntimeException failure) {
            RenderBudget.Exceeded exceeded = RenderBudget.find(failure);

            if (exceeded == null) {
                throw failure;
            }

            throw switch (exceeded.kind()) {
                case TIMEOUT -> new RenderTimeoutException(exceeded.getMessage());
                case LIMIT -> new RenderLimitExceededException(
                        exceeded.limit(),
                        exceeded.getMessage()
                );
                case INTERRUPTED -> {
                    Thread.currentThread().interrupt();
                    yield new RenderException(exceeded.getMessage());
                }
            };
        }
    }

    private RenderResult renderWithinBudget(RenderRequest request)
            throws FiscaPdfMakerException {
        if (request.outputFormat() != OutputFormat.PDF) {
            throw new UnsupportedFormatException(
                    "Only PDF output is supported"
            );
        }

        InputDocument input = request.inputDocument();
        RenderOptions options = request.options();

        if (options.maxInputBytes().isPresent()
                && input.size() > options.maxInputBytes().getAsLong()) {
            throw new RenderLimitExceededException(
                    RenderLimitExceededException.Limit.INPUT_BYTES,
                    "Input document has " + input.size()
                            + " bytes, more than the limit of "
                            + options.maxInputBytes().getAsLong()
            );
        }

        byte[] content = input.content();

        if (OoxmlPackageGuard.looksLikeZip(content)) {
            new OoxmlPackageGuard(packageLimits.restrictedBy(options))
                    .inspect(content);
        } else if (OoxmlPackageGuard.isEncryptedPackage(content)) {
            throw new DocumentSecurityException(
                    "Input is a password-protected Office document; "
                            + "remove the password before converting it"
            );
        }

        DocumentFormat detected = formatDetector.detect(content);

        if (detected != DocumentFormat.DOCX
                && detected != DocumentFormat.XLSX
                && detected != DocumentFormat.PPTX) {
            throw new UnsupportedFormatException(
                    "Only DOCX, XLSX and PPTX input are supported; "
                            + "detected " + detected
            );
        }

        if (request.documentFormat() != DocumentFormat.AUTO
                && request.documentFormat() != detected) {
            throw new UnsupportedFormatException(
                    "Requested input format "
                            + request.documentFormat()
                            + " does not match detected format "
                            + detected
            );
        }

        RenderedPdf rendered;

        try {
            rendered = switch (detected) {
                case XLSX -> new XlsxRenderer(
                        fonts, options.formulaRecalculation(), backend
                ).render(content);
                case PPTX -> new PptxRenderer(fonts, backend).render(content);
                default -> renderDocx(content);
            };
        } catch (RuntimeException exception) {
            throw new RenderException(
                    "Could not render " + detected + " as PDF",
                    exception
            );
        }

        requireCompletePdf(rendered, detected);

        if (request.options().failOnWarnings()
                && !rendered.warnings().isEmpty()) {
            throw new RenderException(
                    strictModeFailureMessage(
                            rendered.warnings()
                    )
            );
        }

        return new RenderResult(
                rendered.bytes(),
                OutputFormat.PDF,
                new RenderMetadata(
                        detected,
                        OutputFormat.PDF,
                        rendered.pageCount()
                ),
                rendered.warnings()
        );
    }

    /**
     * Rejects output that is not a finished PDF so callers never receive a
     * partially written document.
     */
    static void requireCompletePdf(
            RenderedPdf rendered,
            DocumentFormat format
    ) throws RenderException {
        byte[] bytes = rendered.bytes();
        String failure = null;

        if (rendered.pageCount() < 1) {
            failure = "no page was produced";
        } else if (bytes.length < 8
                || !new String(bytes, 0, 5, StandardCharsets.ISO_8859_1)
                .equals("%PDF-")) {
            failure = "output does not start with a PDF header";
        } else {
            int from = Math.max(0, bytes.length - PDF_TRAILER_SEARCH_BYTES);
            String tail = new String(
                    bytes,
                    from,
                    bytes.length - from,
                    StandardCharsets.ISO_8859_1
            );

            if (!tail.contains("%%EOF")) {
                failure = "output has no PDF end-of-file marker";
            }
        }

        if (failure != null) {
            throw new RenderException(
                    "Rendering " + format + " produced an incomplete PDF: "
                            + failure
            );
        }
    }

    private String strictModeFailureMessage(
            List<RenderWarning> warnings
    ) {
        StringBuilder message =
                new StringBuilder(
                        "Rendering rejected because "
                                + "failOnWarnings is enabled and "
                )
                        .append(warnings.size())
                        .append(" warning(s) were produced: ");

        for (int index = 0;
             index < warnings.size();
             index++) {
            RenderWarning warning =
                    warnings.get(index);

            if (index > 0) {
                message.append("; ");
            }

            message.append(warning.code())
                    .append(" - ")
                    .append(warning.message());
        }

        return message.toString();
    }

    private RenderedPdf renderDocx(byte[] content)
            throws FiscaPdfMakerException {
        XWPFDocument source = OoxmlPackageGuard.open(
                "DOCX",
                content,
                bytes -> new XWPFDocument(new ByteArrayInputStream(bytes))
        );

        try (source; PdfDocumentHandle output = backend.createDocument();
             RenderFontKit fonts = RenderFontKit.load(output, this.fonts)) {
            DocxStyles styles = DocxStyles.load(source);
            styles.useFontAvailability(fonts::available);
            DocxNumbering numbering = new DocxNumbering(styles);
            DocxBlockLayouter blocks = new DocxBlockLayouter(
                    new DocxParagraphLayouter(
                            fonts,
                            styles,
                            new DocxRunStyleResolver(styles),
                            new DocxParagraphStyleResolver(styles),
                            numbering
                    ),
                    styles
            );

            DocxUnsupportedFeatureDetector unsupportedFeatureDetector =
                    new DocxUnsupportedFeatureDetector();
            unsupportedFeatureDetector.inspectHeadersAndFooters(source);
            unsupportedFeatureDetector.inspectSections(source);

            DocxHeaderFooterResolver headerFooterResolver =
                    new DocxHeaderFooterResolver(source);
            List<XWPFParagraph> paragraphs = source.getParagraphs();
            DocxPageComposer composer = new DocxPageComposer(
                    output,
                    blocks,
                    styles.evenAndOddHeaders()
            );

            composer.startSection(
                    sectionForParagraph(paragraphs, 0, source, headerFooterResolver)
            );

            List<DocxBlockLayouter.Block> pending = new ArrayList<>();
            int paragraphIndex = 0;
            int tableIndex = 0;
            int contentControlIndex = 0;
            // Whether the last body element is a paragraph that does not end its section.
            boolean previousIsSectionParagraph = false;

            for (IBodyElement bodyElement : source.getBodyElements()) {
                if (bodyElement instanceof XWPFParagraph paragraph) {
                    unsupportedFeatureDetector.inspectBodyParagraph(
                            paragraph,
                            paragraphIndex
                    );
                    DocxPageComposer.DocxSection nextSection =
                            paragraphSection(paragraph, headerFooterResolver) != null
                                    && paragraphIndex + 1 < paragraphs.size()
                                    ? sectionForParagraph(paragraphs, paragraphIndex + 1, source,
                                    headerFooterResolver)
                                    : null;

                    /*
                     * Word gives no height to an empty paragraph that only
                     * carries the break before a continuous section, when a
                     * paragraph of the same section precedes it. After a
                     * table, or as the only paragraph of its section, it
                     * takes a full line: measured on gdk-hkd.docx, whose
                     * table is followed by two such paragraphs and a third
                     * empty one that Word pushes to page 2.
                     */
                    if (nextSection == null
                            || !nextSection.continuous()
                            || !DocxBlockLayouter.isEmptyParagraph(paragraph)
                            || !previousIsSectionParagraph) {
                        pending.add(new DocxBlockLayouter.ParagraphBlock(paragraph));
                    }

                    previousIsSectionParagraph = nextSection == null;

                    if (nextSection != null) {
                        /*
                         * An empty paragraph that only carries a break to a
                         * new page is dropped when it no longer fits: in
                         * hd_dongduong_cn.docx it follows a line at the foot
                         * of page 3, and Word starts the next section on
                         * page 4 without a blank page between.
                         */
                        boolean optionalTail = !nextSection.continuous()
                                && DocxBlockLayouter.isEmptyParagraph(paragraph);
                        flush(composer, blocks, pending, nextSection.continuous(), optionalTail);
                        composer.startSection(nextSection);
                    }

                    paragraphIndex++;
                } else if (bodyElement instanceof XWPFTable table) {
                    unsupportedFeatureDetector.inspectBodyTable(table, tableIndex);
                    pending.add(new DocxBlockLayouter.TableBlock(table));
                    previousIsSectionParagraph = false;
                    tableIndex++;
                } else if (bodyElement instanceof XWPFSDT) {
                    /*
                     * XWPFSDT does not expose its CTSdtBlock. POI creates
                     * body XWPFSDT elements in the same order as the direct
                     * w:sdt children of w:body.
                     */
                    CTBody body = source.getDocument().getBody();

                    if (contentControlIndex < body.sizeOfSdtArray()) {
                        CTSdtBlock contentControl =
                                body.getSdtArray(contentControlIndex);

                        unsupportedFeatureDetector.inspectBodyContentControl(
                                contentControl,
                                contentControlIndex
                        );

                        if (contentControl.isSetSdtContent()) {
                            pending.addAll(DocxBlockLayouter.blocksOf(
                                    contentControl.getSdtContent(),
                                    source
                            ));
                        }
                    }

                    previousIsSectionParagraph = false;
                    contentControlIndex++;
                }
            }

            flush(composer, blocks, pending, false, false);
            composer.finish();

            ByteArrayOutputStream bytes = RenderBudget.outputBuffer();
            output.write(bytes);

            List<RenderWarning> warnings =
                    new ArrayList<>(unsupportedFeatureDetector.warnings());
            RenderWarning missingGlyphWarning = fonts.missingGlyphWarning(
                    MISSING_GLYPH_WARNING_CODE,
                    "DOCX text"
            );

            if (missingGlyphWarning != null) {
                warnings.add(missingGlyphWarning);
            }

            warnings.addAll(fonts.fontSubstitutionWarnings(
                    FONT_SUBSTITUTED_WARNING_CODE,
                    METRIC_COMPATIBLE_FONT_WARNING_CODE,
                    "DOCX text"
            ));

            return new RenderedPdf(
                    bytes.toByteArray(),
                    composer.pageCount(),
                    warnings
            );
        } catch (IOException | RuntimeException exception) {
            throw new RenderException(
                    "Could not render DOCX as PDF",
                    exception
            );
        }
    }

    private static void flush(
            DocxPageComposer composer,
            DocxBlockLayouter blocks,
            List<DocxBlockLayouter.Block> pending,
            boolean continuousSectionFollows,
            boolean optionalTail
    ) throws IOException {
        if (pending.isEmpty()) {
            return;
        }

        // Space after the last paragraph separates it from a continuous section on the same page.
        List<DocxBlockLayouter.Piece> pieces = new ArrayList<>(blocks.layout(
                pending,
                composer.section().layoutWidth(),
                null,
                DocxParagraphLayouter.FieldValues.PLACEHOLDER,
                continuousSectionFollows,
                false
        ));
        pending.clear();

        if (!optionalTail || pieces.isEmpty() || !(pieces.getLast() instanceof DocxBlockLayouter.LinePiece last)
                || !blank(last)) {
            composer.add(pieces);
            return;
        }

        int tail = pieces.size() - 1;

        if (tail > 0 && pieces.get(tail - 1) instanceof DocxBlockLayouter.Gap) {
            tail--;
        }

        composer.add(pieces.subList(0, tail));
        composer.addIfItFits(pieces.subList(tail, pieces.size()));
    }

    private static boolean blank(DocxBlockLayouter.LinePiece piece) {
        DocxParagraphLayouter.Line line = piece.paragraph().lines().get(piece.index());

        return line.glyphs().isEmpty() && line.pictures().isEmpty() && piece.anchors().isEmpty();
    }

    private DocxPageComposer.DocxSection sectionForParagraph(
            List<XWPFParagraph> paragraphs,
            int paragraphIndex,
            XWPFDocument source,
            DocxHeaderFooterResolver headerFooterResolver
    ) {
        for (int index = paragraphIndex; index < paragraphs.size(); index++) {
            DocxPageComposer.DocxSection spec = paragraphSection(
                    paragraphs.get(index),
                    headerFooterResolver
            );

            if (spec != null) {
                return spec;
            }
        }

        CTBody body = source.getDocument().getBody();

        return body.isSetSectPr()
                ? parseSection(headerFooterResolver, body.getSectPr())
                : DEFAULT_SECTION;
    }

    private DocxPageComposer.DocxSection paragraphSection(
            XWPFParagraph paragraph,
            DocxHeaderFooterResolver headerFooterResolver
    ) {
        if (!paragraph.getCTP().isSetPPr()
                || !paragraph.getCTP().getPPr().isSetSectPr()) {
            return null;
        }

        return parseSection(
                headerFooterResolver,
                paragraph.getCTP().getPPr().getSectPr()
        );
    }

    private DocxPageComposer.DocxSection parseSection(
            DocxHeaderFooterResolver headerFooterResolver,
            CTSectPr section
    ) {
        Node sectionElement = section.getDomNode();
        Element pageSize = DocxStyles.child(sectionElement, "pgSz");
        Element margins = DocxStyles.child(sectionElement, "pgMar");
        Element pageNumbering = DocxStyles.child(sectionElement, "pgNumType");
        Integer pageNumberStart = DocxStyles.integer(
                DocxStyles.attr(pageNumbering, "start")
        );

        return new DocxPageComposer.DocxSection(
                twips(DocxStyles.attr(pageSize, "w"), DEFAULT_SECTION.width()),
                twips(DocxStyles.attr(pageSize, "h"), DEFAULT_SECTION.height()),
                twips(DocxStyles.attr(margins, "left"), DEFAULT_SECTION.left()),
                twips(DocxStyles.attr(margins, "right"), DEFAULT_SECTION.right()),
                twips(DocxStyles.attr(margins, "top"), DEFAULT_SECTION.top()),
                twips(DocxStyles.attr(margins, "bottom"), DEFAULT_SECTION.bottom()),
                twips(DocxStyles.attr(margins, "header"), DEFAULT_SECTION.headerDistance()),
                twips(DocxStyles.attr(margins, "footer"), DEFAULT_SECTION.footerDistance()),
                headerFooterResolver.resolve(section),
                pageNumberStart == null || pageNumberStart < 0
                        ? null
                        : pageNumberStart,
                "continuous".equals(DocxStyles.attr(DocxStyles.child(sectionElement, "type"), "val")),
                columns(DocxStyles.child(sectionElement, "cols"),
                        twips(DocxStyles.attr(pageSize, "w"), DEFAULT_SECTION.width())
                                - twips(DocxStyles.attr(margins, "left"), DEFAULT_SECTION.left())
                                - twips(DocxStyles.attr(margins, "right"), DEFAULT_SECTION.right()))
        );
    }

    /**
     * Text columns of a section as {offset from the left margin, width}, or
     * an empty list for a single column. Equal columns share the text width
     * less the gaps ({@code w:space}, default 0.5in); otherwise each
     * {@code w:col} gives its width and the gap after it.
     */
    static List<float[]> columns(Element columns, float textWidth) {
        Integer count = DocxStyles.integer(DocxStyles.attr(columns, "num"));
        List<float[]> result = new ArrayList<>();

        if (count == null || count < 2) {
            return result;
        }

        Float space = DocxStyles.twips(DocxStyles.attr(columns, "space"));
        float gap = space == null ? 36.0f : space;
        String equalWidth = DocxStyles.attr(columns, "equalWidth");
        boolean equal = !"0".equals(equalWidth) && !"false".equals(equalWidth) && !"off".equals(equalWidth);
        List<Element> explicit = new ArrayList<>();

        for (Node child = columns.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && "col".equals(element.getLocalName())) {
                explicit.add(element);
            }
        }

        float offset = 0.0f;

        if (!equal && explicit.size() >= 2) {
            for (Element column : explicit) {
                Float width = DocxStyles.twips(DocxStyles.attr(column, "w"));
                Float after = DocxStyles.twips(DocxStyles.attr(column, "space"));

                if (width == null || width <= 0.0f) {
                    return new ArrayList<>();
                }

                result.add(new float[]{offset, width});
                offset += width + (after == null ? 0.0f : after);
            }

            return result;
        }

        float width = (textWidth - gap * (count - 1)) / count;

        if (width <= 0.0f) {
            return result;
        }

        for (int index = 0; index < count; index++) {
            result.add(new float[]{offset, width});
            offset += width + gap;
        }

        return result;
    }

    private static float twips(String value, float defaultValue) {
        Float points = DocxStyles.twips(value);
        return points == null ? defaultValue : points;
    }
}
