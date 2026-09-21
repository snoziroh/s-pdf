package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Whether the text of a reference PDF is all in the rendered one: lost
 * content on a document that gets signed is worse than a shifted line.
 *
 * <p>Characters are compared as multisets, which does not depend on where
 * lines break or how a PDF splits words into text runs; words are kept to
 * show what went missing. Whitespace, including Unicode spaces such as
 * NBSP and em space, is ignored and text is NFC-normalized.</p>
 *
 * @param referenceCharacters non-space characters in the reference
 * @param missingCharacters reference characters the rendered PDF has fewer of
 * @param missingWords reference words the rendered PDF has fewer of, with how many are missing
 * @param extraWords rendered words the reference has fewer of, with how many are extra
 */
record TextCoverage(
        int referenceCharacters,
        int missingCharacters,
        Map<String, Integer> missingWords,
        Map<String, Integer> extraWords
) {

    static TextCoverage compare(byte[] rendered, byte[] reference) throws IOException {
        List<String> ours = words(rendered);
        List<String> theirs = words(reference);
        Map<String, Integer> ourCharacters = count(characters(ours));
        Map<String, Integer> theirCharacters = count(characters(theirs));

        return new TextCoverage(
                theirCharacters.values().stream().mapToInt(Integer::intValue).sum(),
                surplus(theirCharacters, ourCharacters).values().stream().mapToInt(Integer::intValue).sum(),
                surplus(count(theirs), count(ours)),
                surplus(count(ours), count(theirs)));
    }

    /** Share of reference characters found in the rendered PDF, 1 when the reference has no text. */
    double characterRatio() {
        return referenceCharacters == 0 ? 1 : 1 - missingCharacters / (double) referenceCharacters;
    }

    static List<String> words(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);

            return Arrays.stream(Normalizer.normalize(stripper.getText(document), Normalizer.Form.NFC)
                            .split("[\\s\\p{Z}]+"))
                    .filter(word -> !word.isEmpty())
                    .toList();
        }
    }

    private static List<String> characters(List<String> words) {
        return words.stream()
                .flatMap(word -> word.codePoints().mapToObj(Character::toString))
                .toList();
    }

    private static <T> Map<T, Integer> count(List<T> items) {
        Map<T, Integer> counts = new LinkedHashMap<>();
        items.forEach(item -> counts.merge(item, 1, Integer::sum));
        return counts;
    }

    /** How many more of each item {@code left} has than {@code right}, in {@code left}'s order. */
    private static <T> Map<T, Integer> surplus(Map<T, Integer> left, Map<T, Integer> right) {
        Map<T, Integer> surplus = new LinkedHashMap<>();
        left.forEach((item, count) -> {
            int more = count - right.getOrDefault(item, 0);

            if (more > 0) {
                surplus.put(item, more);
            }
        });
        return surplus;
    }
}
