package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.RenderWarning;
import vn.fisca.pdfmaker.api.exception.ResourceException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * D25: which font families documents draw that the bundled fonts do not
 * provide, and how each one is drawn on a server without installed fonts or
 * network.
 *
 * <p>Documents are rendered with bundled fonts only, so every family that is
 * not a bundled one shows up in the {@code *_FONT_SUBSTITUTED} warning. Each
 * family is then classified: a metric-compatible substitute (Liberation
 * Serif for Times New Roman) keeps line breaks and placeholder positions of
 * Office; any other substitute moves text, so the family must be shipped
 * with the renderer ({@code fontDirectories}) for deterministic output.</p>
 */
final class FontInventory {

    /** "(Times New Roman -> Liberation Serif, Cambria -> Noto Sans)" at the end of the warning. */
    private static final Pattern PAIRS = Pattern.compile("\\(([^()]*->[^()]*)\\)\\s*$");

    private final FontLibrary bundledOnly;
    private final FontLibrary installed;
    private final Map<String, Set<String>> documentsByFamily = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    /**
     * @param installed library with installed fonts, to show which families
     *        the reference machine has; null to leave that column out
     */
    FontInventory(FontLibrary bundledOnly, FontLibrary installed) {
        this.bundledOnly = bundledOnly;
        this.installed = installed;
    }

    /** Bundled fonts only: no installed fonts, no downloads, no extra directories — the production setup. */
    static FontLibrary bundledOnlyLibrary() throws ResourceException {
        return FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .bundledFonts(true)
                .fontDirectories(List.of())
                .fonts();
    }

    static FontLibrary installedLibrary() throws ResourceException {
        return FiscaPdfMaker.builder()
                .systemFonts(true)
                .downloadFonts(false)
                .bundledFonts(true)
                .fontDirectories(List.of())
                .fonts();
    }

    /** Requested family to drawn family, from the font substitution warnings of one render. */
    static Map<String, String> substitutions(List<RenderWarning> warnings) {
        Map<String, String> pairs = new LinkedHashMap<>();

        for (RenderWarning warning : warnings) {
            if (!warning.code().endsWith("_FONT_SUBSTITUTED")) {
                continue;
            }

            Matcher matcher = PAIRS.matcher(warning.message());

            if (!matcher.find()) {
                throw new IllegalArgumentException("Unexpected substitution warning: " + warning.message());
            }

            for (String pair : matcher.group(1).split(", ")) {
                int arrow = pair.indexOf(" -> ");
                pairs.put(pair.substring(0, arrow).strip(), pair.substring(arrow + 4).strip());
            }
        }

        return pairs;
    }

    void add(String document, List<RenderWarning> warnings) {
        for (String family : substitutions(warnings).keySet()) {
            documentsByFamily.computeIfAbsent(family, ignored -> new TreeSet<>()).add(document);
        }
    }

    List<Family> families() {
        List<Family> families = new ArrayList<>();

        documentsByFamily.forEach((family, documents) -> families.add(new Family(
                family,
                bundledOnly.resolve(family).family(),
                bundledOnly.available(family),
                installed == null ? null : installedAs(family),
                Set.copyOf(documents))));
        families.sort(Comparator.comparingInt((Family family) -> family.documents().size()).reversed()
                .thenComparing(Family::requested, String.CASE_INSENSITIVE_ORDER));

        return families;
    }

    /** Families whose bundled-only rendering moves text relative to Office. */
    List<Family> notMetricCompatible() {
        return families().stream().filter(family -> !family.metricCompatible()).toList();
    }

    String report(int documents) {
        StringBuilder report = new StringBuilder()
                .append("# Font inventory\n\n")
                .append(documents).append(" documents rendered with bundled fonts only (no installed fonts, ")
                .append("no downloads). Families below are not bundled; \"Metric-compatible\" means the ")
                .append("bundled substitute has Office's advance widths, so line breaks and placeholders ")
                .append("do not move.\n\n")
                .append("| Family | Documents | Bundled-only drawn with | Metric-compatible |");

        if (installed != null) {
            report.append(" This machine |");
        }

        report.append("\n|---|---|---|---|").append(installed == null ? "" : "---|").append('\n');

        for (Family family : families()) {
            report.append("| ").append(family.requested())
                    .append(" | ").append(family.documents().size())
                    .append(" | ").append(family.drawnWith())
                    .append(" | ").append(family.metricCompatible() ? "yes" : "**no**")
                    .append(" |");

            if (installed != null) {
                report.append(' ').append(family.installedAs()).append(" |");
            }

            report.append('\n');
        }

        List<Family> moving = notMetricCompatible();
        report.append("\n## Not metric-compatible\n\n");

        if (moving.isEmpty()) {
            report.append("None: bundled fonts render every document like Office.\n");
        }

        for (Family family : moving) {
            report.append("- ").append(family.requested()).append(": ")
                    .append(String.join(", ", new TreeSet<>(family.documents()))).append('\n');
        }

        return report.toString();
    }

    private String installedAs(String family) {
        FontLibrary.Resolution resolution = installed.resolve(family);

        return switch (resolution.source()) {
            case SYSTEM -> "installed";
            case LIBRARY -> "bundled";
            default -> "missing (" + resolution.family() + ")";
        };
    }

    /**
     * @param requested family named by documents
     * @param drawnWith family drawn with bundled fonts only
     * @param metricCompatible whether that family has the requested one's advance widths
     * @param installedAs how the reference machine resolves it, or null
     */
    record Family(String requested, String drawnWith, boolean metricCompatible, String installedAs,
                  Set<String> documents) {
    }
}
