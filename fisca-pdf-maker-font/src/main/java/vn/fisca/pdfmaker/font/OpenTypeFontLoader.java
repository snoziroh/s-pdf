package vn.fisca.pdfmaker.font;

import org.apache.fontbox.ttf.CmapLookup;
import org.apache.fontbox.ttf.HeaderTable;
import org.apache.fontbox.ttf.HorizontalHeaderTable;
import org.apache.fontbox.ttf.NamingTable;
import org.apache.fontbox.ttf.OS2WindowsMetricsTable;
import org.apache.fontbox.ttf.OTFParser;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import vn.fisca.pdfmaker.api.exception.FontException;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.io.IOException;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;

/**
 * FontBox-backed TrueType and OpenType font loader.
 *
 * <p>All FontBox resources are closed before returning. The returned
 * {@link FontFace} contains only library-owned immutable metadata and a
 * defensive copy of the original font bytes.</p>
 */
public final class OpenTypeFontLoader
        implements FontLoader {

    private static final int OPEN_TYPE_CFF_SIGNATURE =
            0x4F54544F;

    private static final int MAC_STYLE_ITALIC =
            0x0002;

    @Override
    public FontFace load(
            byte[] data,
            String sourceName
    ) throws FontException {
        Objects.requireNonNull(
                data,
                "data must not be null"
        );

        if (data.length == 0) {
            throw new FontException(
                    diagnosticPrefix(sourceName)
                            + "font data must not be empty"
            );
        }

        byte[] copiedData =
                data.clone();

        try (TrueTypeFont font =
                     parse(copiedData)) {
            HeaderTable header =
                    requireTable(
                            font.getHeader(),
                            "head",
                            sourceName
                    );

            HorizontalHeaderTable horizontalHeader =
                    requireTable(
                            font.getHorizontalHeader(),
                            "hhea",
                            sourceName
                    );

            NamingTable naming =
                    requireTable(
                            font.getNaming(),
                            "name",
                            sourceName
                    );

            String postScriptName =
                    requiredName(
                            font.getName(),
                            "PostScript name",
                            sourceName
                    );

            String familyName =
                    familyName(
                            naming,
                            postScriptName
                    );

            OS2WindowsMetricsTable os2 =
                    font.getOS2Windows();

            FontWeight weight =
                    resolveWeight(os2);

            FontSlant slant =
                    resolveSlant(header);

            FontMetrics metrics =
                    new FontMetrics(
                            header.getUnitsPerEm(),
                            horizontalHeader.getAscender(),
                            horizontalHeader.getDescender(),
                            horizontalHeader.getLineGap()
                    );

            FontCoverage coverage =
                    readCoverage(font);

            if (coverage.explicitCodePointCount() == 0) {
                throw new FontException(
                        diagnosticPrefix(sourceName)
                                + "font has no usable Unicode cmap entries"
                );
            }

            return new FontFace(
                    new FontFamily(familyName),
                    postScriptName,
                    weight,
                    slant,
                    metrics,
                    coverage,
                    copiedData
            );
        } catch (IOException
                 | IllegalArgumentException
                 | IllegalStateException exception) {
            throw new FontException(
                    diagnosticPrefix(sourceName)
                            + "unable to parse TrueType/OpenType font",
                    exception
            );
        }
    }

    private static TrueTypeFont parse(
            byte[] data
    ) throws IOException {
        RandomAccessReadBuffer input =
                new RandomAccessReadBuffer(data);

        if (isOpenTypeCff(data)) {
            return new OTFParser().parse(input);
        }

        return new TTFParser().parse(input);
    }

    private static boolean isOpenTypeCff(
            byte[] data
    ) {
        if (data.length < 4) {
            return false;
        }

        int signature =
                Byte.toUnsignedInt(data[0]) << 24
                        | Byte.toUnsignedInt(data[1]) << 16
                        | Byte.toUnsignedInt(data[2]) << 8
                        | Byte.toUnsignedInt(data[3]);

        return signature
                == OPEN_TYPE_CFF_SIGNATURE;
    }

    private static FontCoverage readCoverage(
            TrueTypeFont font
    ) throws IOException {
        CmapLookup cmap =
                font.getUnicodeCmapLookup();

        BitSet supported =
                new BitSet(
                        Character.MAX_CODE_POINT + 1
                );

        int glyphCount =
                font.getNumberOfGlyphs();

        for (int glyphId = 1;
             glyphId < glyphCount;
             glyphId++) {
            List<Integer> codePoints =
                    cmap.getCharCodes(glyphId);

            if (codePoints == null) {
                continue;
            }

            for (Integer codePoint : codePoints) {
                if (codePoint != null
                        && Character.isValidCodePoint(
                        codePoint
                )
                        && !(codePoint
                        >= Character.MIN_SURROGATE
                        && codePoint
                        <= Character.MAX_SURROGATE)) {
                    supported.set(codePoint);
                }
            }
        }

        return FontCoverage.fromBitSet(
                supported
        );
    }

    private static FontWeight resolveWeight(
            OS2WindowsMetricsTable os2
    ) {
        if (os2 == null) {
            return FontWeight.NORMAL;
        }

        int value =
                os2.getWeightClass();

        if (value < 1 || value > 1000) {
            return FontWeight.NORMAL;
        }

        return new FontWeight(value);
    }

    private static FontSlant resolveSlant(
            HeaderTable header
    ) {
        return (header.getMacStyle()
                & MAC_STYLE_ITALIC) != 0
                ? FontSlant.ITALIC
                : FontSlant.NORMAL;
    }

    private static String familyName(
            NamingTable naming,
            String postScriptName
    ) {
        String family =
                naming.getFontFamily();

        if (family != null
                && !family.isBlank()) {
            return family;
        }

        int separator =
                postScriptName.indexOf('-');

        if (separator > 0) {
            return postScriptName
                    .substring(0, separator);
        }

        return postScriptName;
    }

    private static String requiredName(
            String value,
            String description,
            String sourceName
    ) throws FontException {
        if (value == null
                || value.isBlank()) {
            throw new FontException(
                    diagnosticPrefix(sourceName)
                            + "font has no "
                            + description
            );
        }

        return value;
    }

    private static <T> T requireTable(
            T table,
            String tableName,
            String sourceName
    ) throws FontException {
        if (table == null) {
            throw new FontException(
                    diagnosticPrefix(sourceName)
                            + "font is missing required table "
                            + tableName
            );
        }

        return table;
    }

    private static String diagnosticPrefix(
            String sourceName
    ) {
        if (sourceName == null
                || sourceName.isBlank()) {
            return "";
        }

        return sourceName.trim() + ": ";
    }
}