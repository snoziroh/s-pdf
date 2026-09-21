package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Batch comparison of real documents with Word/Excel and with Gotenberg
 * (LibreOffice), over the three conversions workflow-module makes of a
 * template: as uploaded, highlighted, and filled with values.
 *
 * <p>References are looked up by the variant's file name:
 * {@code <office>/<name>.reference.pdf} from {@code tools/export-office-reference.ps1}
 * and {@code <gotenberg>/<name>.gotenberg.pdf} from
 * {@code tools/export-gotenberg-reference.ps1}. A missing reference leaves
 * its columns empty instead of failing.</p>
 */
final class CorpusComparison {

    /** {@code *_NOT_RENDERED} codes whose content is still all there, laid out or decorated differently. */
    private static final Set<String> LAYOUT_ONLY = Set.of(
            "DOCX_PAGE_BORDERS_NOT_RENDERED",
            "DOCX_LINE_NUMBERS_NOT_RENDERED");

    enum Variant { ORIGINAL, HIGHLIGHTED, FILLED }

    /** One document to convert: a corpus file or a variant derived from it. */
    record Input(String source, Variant variant, String fileName, byte[] bytes) {
    }

    /**
     * @param office ours against Word/Excel
     * @param officeText Word/Excel text found in ours
     * @param gotenberg ours against Gotenberg
     * @param gotenbergAgainstOffice Gotenberg against Word/Excel, how far today's previews sit from Office
     */
    record Row(Input input, String failure, int pages, List<RenderWarning> warnings,
               OfficeReferenceComparison office, TextCoverage officeText,
               OfficeReferenceComparison gotenberg, OfficeReferenceComparison gotenbergAgainstOffice) {

        boolean rendered() {
            return failure == null;
        }

        List<String> droppingWarnings() {
            return warnings.stream().map(RenderWarning::code).filter(CorpusComparison::dropsContent)
                    .distinct().toList();
        }
    }

    private CorpusComparison() {
    }

    /**
     * Warning codes that mean something of the document is not in the PDF
     * (as opposed to drawn differently). Those break the acceptance rule.
     */
    static boolean dropsContent(String code) {
        return (code.endsWith("_NOT_RENDERED") && !LAYOUT_ONLY.contains(code))
                || code.startsWith("DOCX_UNSUPPORTED_")
                || code.endsWith("_MISSING_GLYPHS_REPLACED");
    }

    /**
     * The corpus file, plus its highlighted and filled variants when it has
     * placeholders. Values come from {@code <name>.values.properties} (UTF-8)
     * next to the file when present, else {@link WorkflowTemplateVariants#sampleValues}.
     */
    static List<Input> variants(Path file) throws IOException {
        String name = file.getFileName().toString();
        byte[] bytes = Files.readAllBytes(file);
        List<Input> inputs = new ArrayList<>();
        inputs.add(new Input(name, Variant.ORIGINAL, name, bytes));
        List<String> codes = WorkflowTemplateVariants.codes(bytes, name);

        if (codes.isEmpty()) {
            return inputs;
        }

        Map<String, String> values = WorkflowTemplateVariants.sampleValues(codes);
        Path valuesFile = file.resolveSibling(name + ".values.properties");

        if (Files.isRegularFile(valuesFile)) {
            Properties properties = new Properties();

            try (Reader reader = Files.newBufferedReader(valuesFile, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }

            properties.stringPropertyNames().forEach(code -> values.put(code, properties.getProperty(code)));
        }

        inputs.add(new Input(name, Variant.HIGHLIGHTED, variantName(name, "highlighted"),
                WorkflowTemplateVariants.highlight(bytes, name)));
        inputs.add(new Input(name, Variant.FILLED, variantName(name, "filled"),
                WorkflowTemplateVariants.fill(bytes, name, values)));
        return inputs;
    }

    private static String variantName(String name, String suffix) {
        int dot = name.lastIndexOf('.');
        return name.substring(0, dot) + "." + suffix + name.substring(dot);
    }

    static Row compare(Input input, DocumentRenderer renderer, Path office, Path gotenberg, Path outputs)
            throws IOException {
        RenderResult result;

        try {
            result = renderer.render(RenderRequest.builder(InputDocument.of(input.bytes(), input.fileName())).build());
        } catch (Exception exception) {
            return new Row(input, causes(exception), 0, List.of(), null, null, null, null);
        }

        byte[] ours = result.output();
        Files.write(outputs.resolve(input.fileName() + ".pdf"), ours);
        byte[] officePdf = read(office.resolve(input.fileName() + ".reference.pdf"));
        byte[] gotenbergPdf = read(gotenberg.resolve(input.fileName() + ".gotenberg.pdf"));

        return new Row(input, null, result.metadata().pageCount(), result.warnings(),
                officePdf == null ? null : OfficeReferenceComparison.compare(ours, officePdf),
                officePdf == null ? null : TextCoverage.compare(ours, officePdf),
                gotenbergPdf == null ? null : OfficeReferenceComparison.compare(ours, gotenbergPdf),
                officePdf == null || gotenbergPdf == null ? null
                        : OfficeReferenceComparison.compare(gotenbergPdf, officePdf));
    }

    private static String causes(Throwable exception) {
        List<String> causes = new ArrayList<>();

        for (Throwable cause = exception; cause != null && causes.size() < 5; cause = cause.getCause()) {
            causes.add(cause.getClass().getSimpleName() + ": " + cause.getMessage());
        }

        return String.join(" ← ", causes);
    }

    private static byte[] read(Path file) throws IOException {
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    }

    static String report(List<Row> rows, double tolerance, String fonts) {
        List<String> lines = new ArrayList<>();
        List<Row> rendered = rows.stream().filter(Row::rendered).toList();
        List<Row> withOffice = rendered.stream().filter(row -> row.office() != null).toList();
        int placeholders = withOffice.stream()
                .mapToInt(row -> row.office().placeholders().size() + row.office().missing().size()).sum();
        int placed = withOffice.stream().mapToInt(row -> row.office().withinTolerance(tolerance)).sum();

        lines.add("# Real-file corpus comparison\n");
        lines.add(String.format(Locale.ROOT, "Fonts: %s. Tolerance: %.1fpt (left edge, baseline, box top). "
                        + "%d files, %d documents including variants.\n", fonts, tolerance,
                rows.stream().map(row -> row.input().source()).distinct().count(), rows.size()));

        lines.add("## Acceptance\n");
        lines.add("| Criterion | Result |");
        lines.add("|---|---|");
        lines.add(ratio("Rendered without error", rendered.size(), rows.size()));
        lines.add(ratio("Same page count as Word/Excel",
                count(withOffice, row -> row.pages() == row.office().referencePages()), withOffice.size()));
        lines.add(ratio("Placeholders on Word/Excel's page and within tolerance", placed, placeholders));
        lines.add(ratio("No Word/Excel character missing",
                count(withOffice, row -> row.officeText().missingCharacters() == 0), withOffice.size()));
        lines.add(ratio("No content-dropping warning",
                count(rendered, row -> row.droppingWarnings().isEmpty()), rendered.size()));
        lines.add("| Without Word/Excel reference | " + (rendered.size() - withOffice.size()) + " |");
        lines.add("| Without Gotenberg reference | "
                + count(rendered, row -> row.gotenberg() == null) + " |\n");

        lines.add("## Documents\n");
        lines.add("| Document | Pages ours / Office / Gotenberg | Placeholders | Within tolerance | Wrong page "
                + "| Missing / extra | Worst vs Office pt | Office text found | Content-dropping warnings "
                + "| Within tolerance vs Gotenberg | Gotenberg within tolerance vs Office "
                + "| Worst move pdf-maker vs Gotenberg pt | Worst move Gotenberg vs Office pt |");
        lines.add("|---|---|---|---|---|---|---|---|---|---|---|---|---|");
        rows.forEach(row -> lines.add(documentRow(row, tolerance)));

        lines.add("\n## Placeholder relocation evidence\n");
        lines.add("Movement is `max(abs(dx), abs(dy))` on the placeholder's left and lower edges. "
                + "It matches A4 and deliberately excludes box-top differences caused by font descriptors.\n");
        lines.add("| Comparison | Expected | Same page | Wrong page | Missing / extra | p50 pt | p90 pt "
                + "| p95 pt | Max pt | <=2pt | <=4pt | <=6pt | <=8pt | <=12pt | <=18pt | <=24pt |");
        lines.add("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|");
        lines.add(relocationRow("pdf-maker vs Gotenberg", rendered.stream()
                .map(Row::gotenberg).filter(comparison -> comparison != null).toList()));
        lines.add(relocationRow("pdf-maker vs Word/Excel", rendered.stream()
                .map(Row::office).filter(comparison -> comparison != null).toList()));
        lines.add(relocationRow("Gotenberg vs Word/Excel", rendered.stream()
                .map(Row::gotenbergAgainstOffice).filter(comparison -> comparison != null).toList()));

        lines.add("\n## Warnings by frequency\n");
        lines.add("| Code | Drops content | Documents |");
        lines.add("|---|---|---|");
        Map<String, Long> frequency = rendered.stream()
                .flatMap(row -> row.warnings().stream().map(RenderWarning::code).distinct())
                .collect(Collectors.groupingBy(code -> code, TreeMap::new, Collectors.counting()));
        frequency.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(entry -> lines.add("| " + entry.getKey() + " | "
                        + (dropsContent(entry.getKey()) ? "yes" : "") + " | " + entry.getValue() + " |"));

        lines.add("\n## Word/Excel text not found\n");
        withOffice.stream().filter(row -> row.officeText().missingCharacters() > 0).forEach(row -> lines.add(
                String.format(Locale.ROOT, "- **%s**: %d of %d characters; words: %s; extra words: %s",
                        label(row), row.officeText().missingCharacters(), row.officeText().referenceCharacters(),
                        words(row.officeText().missingWords()), words(row.officeText().extraWords()))));

        lines.add("\n## Placeholders off Word/Excel\n");
        withOffice.forEach(row -> {
            row.office().placeholders().stream()
                    .filter(delta -> !delta.samePage() || delta.distance() > tolerance)
                    .forEach(delta -> lines.add(String.format(Locale.ROOT,
                            "- **%s** `%s`: page %d / %d, dx=%.1f dy=%.1f dTop=%.1f", label(row), delta.key(),
                            delta.page(), delta.referencePage(), delta.dx(), delta.dy(), delta.dTop())));
            row.office().missing().forEach(key -> lines.add("- **" + label(row) + "** `" + key + "`: missing"));
            row.office().unexpected().forEach(key -> lines.add("- **" + label(row) + "** `" + key + "`: extra"));
        });

        lines.add("\n## Failures\n");
        rows.stream().filter(row -> !row.rendered())
                .forEach(row -> lines.add("- **" + label(row) + "**: " + row.failure()));

        return String.join("\n", lines) + "\n";
    }

    static String relocationRow(String label, List<OfficeReferenceComparison> comparisons) {
        int expected = comparisons.stream()
                .mapToInt(comparison -> comparison.placeholders().size() + comparison.missing().size()).sum();
        int wrongPage = comparisons.stream().mapToInt(OfficeReferenceComparison::placeholdersOnWrongPage).sum();
        int missing = comparisons.stream().mapToInt(comparison -> comparison.missing().size()).sum();
        int extra = comparisons.stream().mapToInt(comparison -> comparison.unexpected().size()).sum();
        double[] movement = comparisons.stream().flatMap(comparison -> comparison.placeholders().stream())
                .filter(OfficeReferenceComparison.Delta::samePage)
                .mapToDouble(OfficeReferenceComparison.Delta::relocationDistance).sorted().toArray();

        return String.format(Locale.ROOT,
                "| %s | %d | %d | %d | %d / %d | %.1f | %.1f | %.1f | %.1f "
                        + "| %d | %d | %d | %d | %d | %d | %d |",
                label, expected, movement.length, wrongPage, missing, extra,
                percentile(movement, 0.50), percentile(movement, 0.90), percentile(movement, 0.95),
                movement.length == 0 ? 0 : movement[movement.length - 1],
                within(movement, 2), within(movement, 4), within(movement, 6), within(movement, 8),
                within(movement, 12), within(movement, 18), within(movement, 24));
    }

    private static double percentile(double[] sorted, double quantile) {
        if (sorted.length == 0) {
            return 0;
        }
        int index = Math.max(0, (int) Math.ceil(quantile * sorted.length) - 1);
        return sorted[index];
    }

    private static int within(double[] values, double threshold) {
        return (int) Arrays.stream(values).filter(value -> value <= threshold).count();
    }

    private static String documentRow(Row row, double tolerance) {
        if (!row.rendered()) {
            return "| " + label(row) + " | FAILED | | | | | | | | | | | |";
        }

        OfficeReferenceComparison office = row.office();
        OfficeReferenceComparison.Delta worst = office == null ? null : office.worst();

        return String.join(" | ",
                "| " + label(row),
                row.pages() + " / " + (office == null ? "-" : office.referencePages()) + " / "
                        + (row.gotenberg() == null ? "-" : row.gotenberg().referencePages()),
                office == null ? "-" : String.valueOf(office.placeholders().size() + office.missing().size()),
                office == null ? "-" : String.valueOf(office.withinTolerance(tolerance)),
                office == null ? "-" : String.valueOf(office.placeholdersOnWrongPage()),
                office == null ? "-" : office.missing().size() + " / " + office.unexpected().size(),
                worst == null ? "-" : String.format(Locale.ROOT, "%.1f", worst.distance()),
                row.officeText() == null ? "-"
                        : String.format(Locale.ROOT, "%.2f%%", row.officeText().characterRatio() * 100),
                String.join(", ", row.droppingWarnings()),
                row.gotenberg() == null ? "-" : row.gotenberg().withinTolerance(tolerance) + " / "
                        + (row.gotenberg().placeholders().size() + row.gotenberg().missing().size()),
                row.gotenbergAgainstOffice() == null ? "-"
                        : row.gotenbergAgainstOffice().withinTolerance(tolerance) + " / "
                        + (row.gotenbergAgainstOffice().placeholders().size()
                        + row.gotenbergAgainstOffice().missing().size()),
                relocationWorst(row.gotenberg()),
                relocationWorst(row.gotenbergAgainstOffice())) + " |";
    }

    private static String relocationWorst(OfficeReferenceComparison comparison) {
        if (comparison == null || comparison.placeholders().isEmpty()) {
            return "-";
        }
        return String.format(Locale.ROOT, "%.1f", comparison.worstRelocationDistance());
    }

    private static String label(Row row) {
        return row.input().source() + (row.input().variant() == Variant.ORIGINAL ? ""
                : " (" + row.input().variant().name().toLowerCase(Locale.ROOT) + ")");
    }

    private static String words(Map<String, Integer> words) {
        return words.isEmpty() ? "-" : words.entrySet().stream().limit(20)
                .map(entry -> "`" + entry.getKey().replace("|", "\\|").replace("`", "'") + "`"
                        + (entry.getValue() > 1 ? "×" + entry.getValue() : ""))
                .collect(Collectors.joining(" ")) + (words.size() > 20 ? " …" : "");
    }

    private static int count(List<Row> rows, Predicate<Row> predicate) {
        return (int) rows.stream().filter(predicate).count();
    }

    private static String ratio(String criterion, int passed, int total) {
        return "| " + criterion + " | " + passed + " / " + total + (passed == total ? "" : " ✗") + " |";
    }
}
