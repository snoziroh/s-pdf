package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.style.LineSpacing;
import vn.fisca.pdfmaker.text.TextMeasurement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Resolves paragraph line-spacing policy into fixed-point line height.
 */
final class LineHeightResolver {

    LayoutUnit resolve(
            LineSpacing lineSpacing,
            TextMeasurement measurement
    ) throws LayoutException {
        Objects.requireNonNull(
                measurement,
                "measurement must not be null"
        );

        return resolve(
                lineSpacing,
                measurement.lineHeight()
        );
    }

    LayoutUnit resolve(
            LineSpacing lineSpacing,
            LayoutUnit normalHeight
    ) throws LayoutException {
        Objects.requireNonNull(
                lineSpacing,
                "lineSpacing must not be null"
        );

        Objects.requireNonNull(
                normalHeight,
                "normalHeight must not be null"
        );

        if (!normalHeight.isPositive()) {
            throw new LayoutException(
                    "Normal text line height must be greater than zero"
            );
        }

        LayoutUnit resolved =
                switch (lineSpacing) {
                    case LineSpacing.Normal ignored ->
                            normalHeight;

                    case LineSpacing.Exact exact ->
                            requirePositive(
                                    exact.height(),
                                    "Exact line height"
                            );

                    case LineSpacing.AtLeast atLeast ->
                            maximum(
                                    normalHeight,
                                    requireNonNegative(
                                            atLeast.minimumHeight(),
                                            "Minimum line height"
                                    )
                            );

                    case LineSpacing.Multiple multiple ->
                            multiply(
                                    normalHeight,
                                    multiple.permille()
                            );
                };

        if (!resolved.isPositive()) {
            throw new LayoutException(
                    "Resolved line height must be greater than zero"
            );
        }

        return resolved;
    }

    private static LayoutUnit multiply(
            LayoutUnit value,
            int permille
    ) {
        BigDecimal scaled =
                BigDecimal.valueOf(
                                value.rawValue()
                        )
                        .multiply(
                                BigDecimal.valueOf(
                                        permille
                                )
                        )
                        .divide(
                                BigDecimal.valueOf(1_000),
                                0,
                                RoundingMode.HALF_UP
                        );

        return LayoutUnit.ofRaw(
                scaled.longValueExact()
        );
    }

    private static LayoutUnit maximum(
            LayoutUnit first,
            LayoutUnit second
    ) {
        return first.compareTo(second) >= 0
                ? first
                : second;
    }

    private static LayoutUnit requirePositive(
            LayoutUnit value,
            String name
    ) throws LayoutException {
        if (!value.isPositive()) {
            throw new LayoutException(
                    name + " must be greater than zero"
            );
        }

        return value;
    }

    private static LayoutUnit requireNonNegative(
            LayoutUnit value,
            String name
    ) throws LayoutException {
        if (value.isNegative()) {
            throw new LayoutException(
                    name + " must not be negative"
            );
        }

        return value;
    }
}