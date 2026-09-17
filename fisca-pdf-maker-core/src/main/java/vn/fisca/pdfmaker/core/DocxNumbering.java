package vn.fisca.pdfmaker.core;

import org.w3c.dom.Element;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * List numbering: level definitions, counters and label text.
 *
 * <p>As in Word, counters belong to the abstract list definition, so
 * numbering instances sharing one continue each other's sequence; a
 * start override restarts its level when its instance is first used.
 * Counters advance in layout order and starting a level resets all deeper
 * levels.</p>
 */
final class DocxNumbering {

    /**
     * Symbol and Wingdings code points (low byte of U+F0xx) mapped to the
     * Unicode characters Noto Sans can draw.
     */
    private static final Map<Integer, String> SYMBOL = Map.of(
            0xB7, "•",
            0xA8, "○",
            0x2D, "–",
            0x6F, "o"
    );

    private static final Map<Integer, String> WINGDINGS = Map.ofEntries(
            Map.entry(0xA7, "▪"),
            Map.entry(0xD8, "➢"),
            Map.entry(0xFC, "✓"),
            Map.entry(0xFB, "✗"),
            Map.entry(0x76, "❖"),
            Map.entry(0x71, "❑"),
            Map.entry(0x6E, "■"),
            Map.entry(0x6C, "●"),
            Map.entry(0x75, "◆"),
            Map.entry(0xA8, "◻"),
            Map.entry(0x9F, "•"),
            Map.entry(0xE0, "→"),
            Map.entry(0xE8, "➔"),
            Map.entry(0x77, "⬥")
    );

    private final DocxStyles styles;
    private final Map<String, int[]> counters = new HashMap<>();
    private final Set<String> usedInstances = new HashSet<>();

    DocxNumbering(DocxStyles styles) {
        this.styles = styles;
    }

    Level level(String numId, int level) {
        Element num = styles.numberingInstance(numId);

        if (num == null) {
            return null;
        }

        Element override = null;

        for (Element candidate : DocxStyles.children(num, "lvlOverride")) {
            if (Integer.valueOf(level).equals(
                    DocxStyles.integer(DocxStyles.attr(candidate, "ilvl")))) {
                override = candidate;
            }
        }

        Element definition = DocxStyles.child(override, "lvl");

        if (definition == null) {
            definition = abstractLevel(
                    DocxStyles.attr(DocxStyles.child(num, "abstractNumId"), "val"),
                    level,
                    0
            );
        }

        if (definition == null) {
            return null;
        }

        Integer start = DocxStyles.integer(
                DocxStyles.attr(DocxStyles.child(definition, "start"), "val"));
        Integer startOverride = DocxStyles.integer(
                DocxStyles.attr(DocxStyles.child(override, "startOverride"), "val"));

        String format = DocxStyles.attr(DocxStyles.child(definition, "numFmt"), "val");
        String suffix = DocxStyles.attr(DocxStyles.child(definition, "suff"), "val");
        String justification = DocxStyles.attr(DocxStyles.child(definition, "lvlJc"), "val");

        return new Level(
                format == null ? "decimal" : format,
                DocxStyles.attr(DocxStyles.child(definition, "lvlText"), "val"),
                startOverride != null ? startOverride : start == null ? 1 : start,
                suffix == null ? "tab" : suffix,
                justification == null ? "left" : justification,
                DocxStyles.child(definition, "pPr"),
                DocxStyles.child(definition, "rPr")
        );
    }

    private Element abstractLevel(String abstractId, int level, int depth) {
        Element abstractNum = styles.abstractNumbering(abstractId);

        if (abstractNum == null || depth > 4) {
            return null;
        }

        for (Element candidate : DocxStyles.children(abstractNum, "lvl")) {
            if (Integer.valueOf(level).equals(
                    DocxStyles.integer(DocxStyles.attr(candidate, "ilvl")))) {
                return candidate;
            }
        }

        String link = DocxStyles.attr(DocxStyles.child(abstractNum, "numStyleLink"), "val");
        Element linkedStyle = styles.style(link);
        String linkedNumId = DocxStyles.attr(
                DocxStyles.child(
                        DocxStyles.child(DocxStyles.child(linkedStyle, "pPr"), "numPr"),
                        "numId"
                ),
                "val"
        );
        Element linkedNum = styles.numberingInstance(linkedNumId);

        return linkedNum == null
                ? null
                : abstractLevel(
                DocxStyles.attr(DocxStyles.child(linkedNum, "abstractNumId"), "val"),
                level,
                depth + 1
        );
    }

    /**
     * Advances the counter of a level and returns its label text, or
     * {@code null} when the level has no visible label.
     */
    String nextLabel(String numId, int levelIndex, Level level) {
        Element num = styles.numberingInstance(numId);
        String abstractId = DocxStyles.attr(DocxStyles.child(num, "abstractNumId"), "val");
        int[] values = counters.computeIfAbsent(abstractId == null ? "num:" + numId : abstractId,
                ignored -> new int[9]);

        if (usedInstances.add(numId) && num != null) {
            for (Element override : DocxStyles.children(num, "lvlOverride")) {
                Integer overridden = DocxStyles.integer(DocxStyles.attr(override, "ilvl"));

                if (overridden != null && overridden >= 0 && overridden < values.length
                        && (DocxStyles.child(override, "startOverride") != null
                        || DocxStyles.child(override, "lvl") != null)) {
                    values[overridden] = 0;
                }
            }
        }

        if (values[levelIndex] == 0) {
            values[levelIndex] = level.start();
        } else {
            values[levelIndex]++;
        }

        for (int deeper = levelIndex + 1; deeper < values.length; deeper++) {
            values[deeper] = 0;
        }

        if ("none".equals(level.format()) || level.text() == null) {
            return null;
        }

        String text = level.text();

        if ("bullet".equals(level.format())) {
            return bullet(text, level.runProperties());
        }

        StringBuilder label = new StringBuilder();

        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);

            if (character == '%'
                    && index + 1 < text.length()
                    && Character.isDigit(text.charAt(index + 1))) {
                int referenced = text.charAt(index + 1) - '1';
                index++;

                if (referenced < 0 || referenced > 8) {
                    continue;
                }

                Level referencedLevel = referenced == levelIndex
                        ? level
                        : level(numId, referenced);
                int value = values[referenced] == 0 && referencedLevel != null
                        ? referencedLevel.start()
                        : values[referenced];

                label.append(format(
                        value,
                        referencedLevel == null ? "decimal" : referencedLevel.format()
                ));
            } else {
                label.append(character);
            }
        }

        return label.toString();
    }

    private static String bullet(String text, Element runProperties) {
        if (text.isEmpty()) {
            return "";
        }

        String font = DocxStyles.attr(DocxStyles.child(runProperties, "rFonts"), "ascii");
        StringBuilder result = new StringBuilder();

        text.codePoints().forEach(codePoint -> result.append(symbol(font, codePoint)));

        return result.toString();
    }

    /**
     * Maps a character from a symbol font to a drawable Unicode character.
     */
    static String symbol(String font, int codePoint) {
        int low = codePoint >= 0xF000 && codePoint <= 0xF0FF
                ? codePoint - 0xF000
                : codePoint;
        String normalizedFont = font == null ? "" : font.toLowerCase(Locale.ROOT);

        if (normalizedFont.startsWith("wingdings")) {
            return WINGDINGS.getOrDefault(low, "•");
        }

        if (normalizedFont.equals("symbol")) {
            return SYMBOL.getOrDefault(low, "•");
        }

        if (Character.getType(codePoint) == Character.PRIVATE_USE) {
            return SYMBOL.getOrDefault(low, WINGDINGS.getOrDefault(low, "•"));
        }

        return new String(Character.toChars(codePoint));
    }

    static String format(int value, String numberFormat) {
        return switch (numberFormat) {
            case "lowerLetter" -> letters(value, false);
            case "upperLetter" -> letters(value, true);
            case "lowerRoman" -> roman(value).toLowerCase(Locale.ROOT);
            case "upperRoman" -> roman(value);
            case "decimalZero" -> value < 10 ? "0" + value : Integer.toString(value);
            case "none" -> "";
            default -> Integer.toString(value);
        };
    }

    private static String letters(int value, boolean upper) {
        if (value <= 0) {
            return Integer.toString(value);
        }

        char letter = (char) ((upper ? 'A' : 'a') + (value - 1) % 26);
        return String.valueOf(letter).repeat((value - 1) / 26 + 1);
    }

    private static String roman(int value) {
        if (value <= 0 || value >= 4000) {
            return Integer.toString(value);
        }

        int[] numbers = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] symbols = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
        StringBuilder result = new StringBuilder();
        int remaining = value;

        for (int index = 0; index < numbers.length; index++) {
            while (remaining >= numbers[index]) {
                result.append(symbols[index]);
                remaining -= numbers[index];
            }
        }

        return result.toString();
    }

    /**
     * A numbering level definition.
     *
     * @param format w:numFmt value
     * @param text w:lvlText pattern
     * @param start first value
     * @param suffix tab, space or nothing
     * @param justification label alignment at the number position
     * @param paragraphProperties level indentation and tabs
     * @param runProperties label formatting
     */
    record Level(
            String format,
            String text,
            int start,
            String suffix,
            String justification,
            Element paragraphProperties,
            Element runProperties
    ) {
    }
}
