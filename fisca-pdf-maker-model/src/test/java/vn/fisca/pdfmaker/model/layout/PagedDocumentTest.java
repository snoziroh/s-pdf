package vn.fisca.pdfmaker.model.layout;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.style.Color;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class PagedDocumentTest {

    @Test
    void shouldCreateSelfContainedPagedDocument() {
        FontResourceId fontId = new FontResourceId("font-main");
        ImageResourceId imageId = new ImageResourceId("image-logo");

        FontResource fontResource = new FontResource(
                fontId,
                "TestFont-Regular",
                new byte[]{1, 2, 3}
        );

        ImageResource imageResource = new ImageResource(
                imageId,
                "image/png",
                new byte[]{4, 5, 6}
        );

        DrawGlyphRun glyphRun = new DrawGlyphRun(
                fontId,
                LayoutUnit.fromPoints(12),
                LayoutUnit.fromPoints(20),
                LayoutUnit.fromPoints(40),
                List.of(
                        new PositionedGlyph(
                                10,
                                LayoutUnit.fromPoints(6),
                                LayoutUnit.ZERO,
                                LayoutUnit.ZERO,
                                "A"
                        )
                ),
                Color.BLACK
        );

        DrawImage image = new DrawImage(
                imageId,
                LayoutUnit.fromPoints(20),
                LayoutUnit.fromPoints(60),
                LayoutUnit.fromPoints(100),
                LayoutUnit.fromPoints(50)
        );

        FixedPage page = new FixedPage(
                LayoutUnit.fromMillimeters(210),
                LayoutUnit.fromMillimeters(297),
                List.of(glyphRun, image)
        );

        PagedDocument document = new PagedDocument(
                List.of(page),
                List.of(fontResource),
                List.of(imageResource)
        );

        assertThat(document.pages()).hasSize(1);
        assertThat(document.fontResources()).hasSize(1);
        assertThat(document.imageResources()).hasSize(1);
        assertThat(document.pages().getFirst().commands())
                .containsExactly(glyphRun, image);
    }

    @Test
    void shouldDefensivelyCopyDocumentCollections() {
        FixedPage page = blankPage();

        List<FixedPage> pages = new ArrayList<>();
        pages.add(page);

        List<FontResource> fonts = new ArrayList<>();
        List<ImageResource> images = new ArrayList<>();

        PagedDocument document = new PagedDocument(
                pages,
                fonts,
                images
        );

        pages.clear();

        assertThat(document.pages()).containsExactly(page);
    }

    @Test
    void shouldDefensivelyCopyFontBytes() {
        byte[] source = {1, 2, 3};

        FontResource resource = new FontResource(
                new FontResourceId("font-1"),
                "Example-Regular",
                source
        );

        source[0] = 99;

        byte[] returned = resource.data();
        returned[1] = 88;

        assertThat(resource.data())
                .containsExactly(1, 2, 3);
    }

    @Test
    void shouldDefensivelyCopyImageBytes() {
        byte[] source = {1, 2, 3};

        ImageResource resource = new ImageResource(
                new ImageResourceId("image-1"),
                "image/png",
                source
        );

        source[0] = 99;

        byte[] returned = resource.data();
        returned[1] = 88;

        assertThat(resource.data())
                .containsExactly(1, 2, 3);
    }

    @Test
    void shouldRejectDocumentWithoutPages() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PagedDocument(
                        List.of(),
                        List.of(),
                        List.of()
                ));
    }

    @Test
    void shouldRejectDuplicateFontResourceIdentifiers() {
        FontResourceId id = new FontResourceId("font-1");

        FontResource first = new FontResource(
                id,
                "Font-One",
                new byte[]{1}
        );

        FontResource second = new FontResource(
                id,
                "Font-Two",
                new byte[]{2}
        );

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PagedDocument(
                        List.of(blankPage()),
                        List.of(first, second),
                        List.of()
                ))
                .withMessageContaining(
                        "Duplicate font resource id"
                );
    }

    @Test
    void shouldRejectDuplicateImageResourceIdentifiers() {
        ImageResourceId id = new ImageResourceId("image-1");

        ImageResource first = new ImageResource(
                id,
                "image/png",
                new byte[]{1}
        );

        ImageResource second = new ImageResource(
                id,
                "image/jpeg",
                new byte[]{2}
        );

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PagedDocument(
                        List.of(blankPage()),
                        List.of(),
                        List.of(first, second)
                ))
                .withMessageContaining(
                        "Duplicate image resource id"
                );
    }

    @Test
    void shouldRejectUnknownFontResourceReference() {
        DrawGlyphRun glyphRun = new DrawGlyphRun(
                new FontResourceId("missing-font"),
                LayoutUnit.fromPoints(12),
                LayoutUnit.ZERO,
                LayoutUnit.fromPoints(20),
                List.of(
                        new PositionedGlyph(
                                10,
                                LayoutUnit.fromPoints(6),
                                LayoutUnit.ZERO,
                                LayoutUnit.ZERO,
                                "A"
                        )
                ),
                Color.BLACK
        );

        FixedPage page = new FixedPage(
                LayoutUnit.fromMillimeters(210),
                LayoutUnit.fromMillimeters(297),
                List.of(glyphRun)
        );

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PagedDocument(
                        List.of(page),
                        List.of(),
                        List.of()
                ))
                .withMessageContaining(
                        "Unknown font resource id"
                );
    }

    @Test
    void shouldRejectUnknownImageResourceReference() {
        DrawImage image = new DrawImage(
                new ImageResourceId("missing-image"),
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.fromPoints(20),
                LayoutUnit.fromPoints(20)
        );

        FixedPage page = new FixedPage(
                LayoutUnit.fromMillimeters(210),
                LayoutUnit.fromMillimeters(297),
                List.of(image)
        );

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PagedDocument(
                        List.of(page),
                        List.of(),
                        List.of()
                ))
                .withMessageContaining(
                        "Unknown image resource id"
                );
    }

    @Test
    void shouldPreserveCommandPaintingOrder() {
        StrokeStyle stroke = new StrokeStyle(
                LayoutUnit.fromPoints(1),
                Color.BLACK
        );

        DrawRectangle background = new DrawRectangle(
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.fromPoints(100),
                LayoutUnit.fromPoints(100),
                new ShapePaint.Fill(Color.WHITE)
        );

        DrawLine foreground = new DrawLine(
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.fromPoints(100),
                LayoutUnit.fromPoints(100),
                stroke
        );

        FixedPage page = new FixedPage(
                LayoutUnit.fromMillimeters(210),
                LayoutUnit.fromMillimeters(297),
                List.of(background, foreground)
        );

        assertThat(page.commands())
                .containsExactly(background, foreground);
    }

    @Test
    void shouldRejectNonPositivePageDimensions() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new FixedPage(
                        LayoutUnit.ZERO,
                        LayoutUnit.fromPoints(100),
                        List.of()
                ));
    }

    private static FixedPage blankPage() {
        return new FixedPage(
                LayoutUnit.fromMillimeters(210),
                LayoutUnit.fromMillimeters(297),
                List.of()
        );
    }
}