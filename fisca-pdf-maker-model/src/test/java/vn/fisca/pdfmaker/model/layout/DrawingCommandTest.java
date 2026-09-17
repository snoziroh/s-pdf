package vn.fisca.pdfmaker.model.layout;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.style.Color;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class DrawingCommandTest {

    @Test
    void shouldDefensivelyCopyGlyphSequence() {
        List<PositionedGlyph> glyphs = new ArrayList<>();

        glyphs.add(new PositionedGlyph(
                42,
                LayoutUnit.fromPoints(6),
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                "A"
        ));

        DrawGlyphRun command = new DrawGlyphRun(
                new FontResourceId("font-1"),
                LayoutUnit.fromPoints(12),
                LayoutUnit.fromPoints(20),
                LayoutUnit.fromPoints(40),
                glyphs,
                Color.BLACK
        );

        glyphs.add(new PositionedGlyph(
                43,
                LayoutUnit.fromPoints(6),
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                "B"
        ));

        assertThat(command.glyphs()).hasSize(1);
        assertThat(command.glyphs().getFirst().glyphId())
                .isEqualTo(42);
    }

    @Test
    void shouldRejectNonPositiveGlyphFontSize() {
        PositionedGlyph glyph = new PositionedGlyph(
                42,
                LayoutUnit.fromPoints(6),
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                "A"
        );

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DrawGlyphRun(
                        new FontResourceId("font-1"),
                        LayoutUnit.ZERO,
                        LayoutUnit.ZERO,
                        LayoutUnit.ZERO,
                        List.of(glyph),
                        Color.BLACK
                ));
    }

    @Test
    void shouldCreateImageCommandWithFixedGeometry() {
        DrawImage command = new DrawImage(
                new ImageResourceId("image-1"),
                LayoutUnit.fromPoints(10),
                LayoutUnit.fromPoints(20),
                LayoutUnit.fromPoints(100),
                LayoutUnit.fromPoints(50)
        );

        assertThat(command.x())
                .isEqualTo(LayoutUnit.fromPoints(10));

        assertThat(command.width())
                .isEqualTo(LayoutUnit.fromPoints(100));
    }

    @Test
    void shouldRejectRectangleWithZeroWidth() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DrawRectangle(
                        LayoutUnit.ZERO,
                        LayoutUnit.ZERO,
                        LayoutUnit.ZERO,
                        LayoutUnit.fromPoints(20),
                        new ShapePaint.Fill(Color.BLACK)
                ));
    }

    @Test
    void shouldRequirePathToBeginWithMoveTo() {
        StrokeStyle stroke = new StrokeStyle(
                LayoutUnit.fromPoints(1),
                Color.BLACK
        );

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DrawPath(
                        List.of(
                                new PathSegment.LineTo(
                                        LayoutUnit.fromPoints(10),
                                        LayoutUnit.fromPoints(10)
                                )
                        ),
                        new ShapePaint.Stroke(stroke),
                        DrawPath.FillRule.NON_ZERO
                ));
    }

    @Test
    void shouldDefensivelyCopyPathSegments() {
        List<PathSegment> segments = new ArrayList<>();

        segments.add(new PathSegment.MoveTo(
                LayoutUnit.ZERO,
                LayoutUnit.ZERO
        ));

        segments.add(new PathSegment.LineTo(
                LayoutUnit.fromPoints(10),
                LayoutUnit.fromPoints(10)
        ));

        DrawPath path = new DrawPath(
                segments,
                new ShapePaint.Fill(Color.BLACK),
                DrawPath.FillRule.NON_ZERO
        );

        segments.add(new PathSegment.ClosePath());

        assertThat(path.segments()).hasSize(2);
    }
}