package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFParagraph;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

final class DocxListLabelResolver {

    private static final String DECIMAL_FORMAT =
            "decimal";

    private static final String BULLET_FORMAT =
            "bullet";

    private final Map<ListLevelKey, Integer> counters =
            new HashMap<>();

    String nextLabel(XWPFParagraph paragraph) {
        BigInteger numberingId =
                paragraph.getNumID();

        if (numberingId == null) {
            return null;
        }

        int level = numberingLevel(paragraph);

        String format = paragraph.getNumFmt();

        if (format == null || format.isBlank()) {
            return null;
        }

        if (BULLET_FORMAT.equalsIgnoreCase(format)) {
            return bulletLabel(
                    paragraph.getNumLevelText()
            );
        }

        if (!DECIMAL_FORMAT.equalsIgnoreCase(format)) {
            return null;
        }

        ListLevelKey key =
                new ListLevelKey(
                        numberingId,
                        level
                );

        int value = counters.compute(
                key,
                (ignored, current) ->
                        current == null
                                ? startingValue(paragraph)
                                : current + 1
        );

        return decimalLabel(
                paragraph.getNumLevelText(),
                level,
                value
        );
    }

    private int numberingLevel(
            XWPFParagraph paragraph
    ) {
        BigInteger level =
                paragraph.getNumIlvl();

        if (level == null || level.signum() < 0) {
            return 0;
        }

        return level.intValue();
    }

    private int startingValue(
            XWPFParagraph paragraph
    ) {
        BigInteger override =
                paragraph.getNumStartOverride();

        if (override == null
                || override.signum() <= 0) {
            return 1;
        }

        return override.intValue();
    }

    private String decimalLabel(
            String levelText,
            int level,
            int value
    ) {
        String placeholder =
                "%" + (level + 1);

        String pattern =
                levelText == null
                        || levelText.isBlank()
                        ? placeholder + "."
                        : levelText;

        return pattern.replace(
                placeholder,
                Integer.toString(value)
        );
    }

    private String bulletLabel(
            String levelText
    ) {
        if (levelText == null
                || levelText.isBlank()
                || containsPrivateUseCharacter(
                levelText
        )) {
            return "\u2022";
        }

        return levelText;
    }

    private boolean containsPrivateUseCharacter(
            String value
    ) {
        return value.codePoints()
                .anyMatch(codePoint ->
                        Character.getType(codePoint)
                                == Character.PRIVATE_USE
                );
    }

    private record ListLevelKey(
            BigInteger numberingId,
            int level
    ) {
    }
}