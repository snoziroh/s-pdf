package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Compares a rendered PDF with an Office reference PDF of the same document on
 * what workflow-module depends on: page count, placeholder page and position,
 * and how many reference lines appear verbatim (a proxy for line breaking).
 */
record OfficeReferenceComparison(
        int pages,
        int referencePages,
        List<Delta> placeholders,
        List<String> missing,
        List<String> unexpected,
        double lineMatch
) {

    /**
     * Offsets of one placeholder, rendered minus reference, in points: {@code dx} of the left edge,
     * {@code dy} of the baseline (layout), {@code dTop} of the box top the analyzer reports, which also
     * depends on the glyph height PDFBox derives from the embedded font descriptor.
     */
    record Delta(String key, int page, int referencePage, double dx, double dy, double dTop) {

        boolean samePage() {
            return page == referencePage;
        }

        /**
         * How far the analyzer's box sits from Office's. All three offsets
         * count: the left edge and the top fix where a signature slot is
         * placed, and the baseline fixes which line the placeholder landed
         * on.
         */
        double distance() {
            return Math.max(Math.abs(dTop), Math.max(Math.abs(dx), Math.abs(dy)));
        }

        /**
         * Movement used by the template migration planner: left edge and
         * lower edge only. The box top is deliberately excluded because it
         * also changes with the embedded font descriptor's glyph height.
         */
        double relocationDistance() {
            return Math.max(Math.abs(dx), Math.abs(dy));
        }
    }

    static OfficeReferenceComparison compare(byte[] rendered, byte[] reference) throws IOException {
        Map<String, PlaceholderBoxes.Box> ours = PlaceholderBoxes.byKey(PlaceholderBoxes.read(rendered));
        Map<String, PlaceholderBoxes.Box> theirs = PlaceholderBoxes.byKey(PlaceholderBoxes.read(reference));
        List<Delta> deltas = new ArrayList<>();
        List<String> missing = new ArrayList<>();

        theirs.forEach((key, expected) -> {
            PlaceholderBoxes.Box actual = ours.get(key);

            if (actual == null) {
                missing.add(key);
            } else {
                deltas.add(new Delta(key, actual.page(), expected.page(),
                        actual.x() - expected.x(),
                        actual.y() + actual.height() - expected.y() - expected.height(),
                        actual.y() - expected.y()));
            }
        });

        List<String> unexpected = ours.keySet().stream().filter(key -> !theirs.containsKey(key)).toList();

        return new OfficeReferenceComparison(pageCount(rendered), pageCount(reference), deltas, missing,
                unexpected, lineMatch(rendered, reference));
    }

    int placeholdersOnWrongPage() {
        return (int) placeholders.stream().filter(delta -> !delta.samePage()).count();
    }

    /** Largest offset among placeholders on the right page, or 0. */
    double worstDistance() {
        return placeholders.stream().filter(Delta::samePage).mapToDouble(Delta::distance).max().orElse(0);
    }

    /** Largest A4 migration movement among placeholders on the right page, or 0. */
    double worstRelocationDistance() {
        return placeholders.stream().filter(Delta::samePage)
                .mapToDouble(Delta::relocationDistance).max().orElse(0);
    }

    Delta worst() {
        return placeholders.stream().filter(Delta::samePage)
                .max((left, right) -> Double.compare(left.distance(), right.distance())).orElse(null);
    }

    /** Median offset of the analyzer's box top, or 0. */
    double medianTopOffset() {
        double[] tops = placeholders.stream().filter(Delta::samePage).mapToDouble(Delta::dTop).sorted().toArray();
        return tops.length == 0 ? 0 : tops[tops.length / 2];
    }

    int withinTolerance(double points) {
        return (int) placeholders.stream()
                .filter(delta -> delta.samePage() && delta.distance() <= points).count();
    }

    String summary(String name, double tolerance) {
        Delta worst = worst();

        return String.format(Locale.ROOT,
                "| %s | %d / %d | %d | %d | %d | %d | %s | %.1f | %.0f%% |",
                name, pages, referencePages, placeholders.size() + missing.size(), withinTolerance(tolerance),
                placeholdersOnWrongPage(), missing.size() + unexpected.size(),
                worst == null ? "-" : String.format(Locale.ROOT,
                        "%.1f (%s dx=%.1f dy=%.1f dTop=%.1f)",
                        worst.distance(), worst.key(), worst.dx(), worst.dy(), worst.dTop()),
                medianTopOffset(), lineMatch * 100);
    }

    static String header(double tolerance) {
        return String.format(Locale.ROOT, """
                | File | Pages (ours / Office) | Placeholders | Within %.1fpt | Wrong page | Missing / extra | Worst offset pt (left, baseline, box top) | Box top offset pt (median) | Office lines matched |
                |---|---|---|---|---|---|---|---|---|""", tolerance);
    }

    private static int pageCount(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return document.getNumberOfPages();
        }
    }

    private static double lineMatch(byte[] rendered, byte[] reference) throws IOException {
        Set<String> ours = new HashSet<>(lines(rendered));
        List<String> theirs = lines(reference);

        return theirs.isEmpty() ? 1 : theirs.stream().filter(ours::contains).count() / (double) theirs.size();
    }

    private static List<String> lines(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);

            return Arrays.stream(stripper.getText(document).split("\\R"))
                    .map(line -> Normalizer.normalize(line, Normalizer.Form.NFC).replaceAll("\\s+", "").strip())
                    .filter(line -> !line.isEmpty())
                    .toList();
        }
    }
}
