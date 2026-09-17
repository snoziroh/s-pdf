package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxInlineImageE2eTest {

    private static final Path FONTS = Path.of(
            "..",
            "fixtures",
            "corpus",
            "fonts"
    );

    @Test
    void rendersInlineImageAsPdfImageXObject()
            throws Exception {
        byte[] source = createDocument();

        DocumentRenderer renderer =
                new DefaultDocumentRenderer(
                        NotoSansFontSet.fromDirectory(
                                FONTS
                        )
                );

        RenderResult result = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(
                                source,
                                "inline-image.bin"
                        )
                ).build()
        );

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages())
                    .isEqualTo(1);

            String extracted =
                    new PDFTextStripper()
                            .getText(pdf)
                            .replaceAll("\\s+", " ")
                            .trim();

            assertThat(extracted).contains(
                    "TEXT BEFORE IMAGE",
                    "TEXT AFTER IMAGE"
            );

            assertThat(extracted.indexOf(
                    "TEXT BEFORE IMAGE"
            )).isLessThan(
                    extracted.indexOf(
                            "TEXT AFTER IMAGE"
                    )
            );

            assertThat(countImages(
                    pdf.getPage(0)
                            .getResources()
            )).isEqualTo(1);
        }
    }

    private byte[] createDocument()
            throws Exception {
        byte[] png = createPng();

        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {

            document.createParagraph()
                    .createRun()
                    .setText("TEXT BEFORE IMAGE");

            var imageRun =
                    document.createParagraph()
                            .createRun();

            try (ByteArrayInputStream imageInput =
                         new ByteArrayInputStream(png)) {
                imageRun.addPicture(
                        imageInput,
                        Document.PICTURE_TYPE_PNG,
                        "inline-test.png",
                        Units.toEMU(120.0),
                        Units.toEMU(60.0)
                );
            }

            document.createParagraph()
                    .createRun()
                    .setText("TEXT AFTER IMAGE");

            document.write(output);
            return output.toByteArray();
        }
    }

    private byte[] createPng()
            throws Exception {
        BufferedImage image =
                new BufferedImage(
                        4,
                        2,
                        BufferedImage.TYPE_INT_RGB
                );

        image.setRGB(0, 0, 0xD32F2F);
        image.setRGB(1, 0, 0x1976D2);
        image.setRGB(2, 0, 0x388E3C);
        image.setRGB(3, 0, 0xFBC02D);

        image.setRGB(0, 1, 0x7B1FA2);
        image.setRGB(1, 1, 0x00796B);
        image.setRGB(2, 1, 0xF57C00);
        image.setRGB(3, 1, 0x455A64);

        try (ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            boolean written = ImageIO.write(
                    image,
                    "png",
                    output
            );

            assertThat(written)
                    .as("PNG ImageIO writer must exist")
                    .isTrue();

            byte[] bytes = output.toByteArray();

            assertThat(bytes)
                    .isNotEmpty();

            return bytes;
        }
    }

    private int countImages(
            PDResources resources
    ) throws Exception {
        int count = 0;

        for (COSName name
                : resources.getXObjectNames()) {
            PDXObject object =
                    resources.getXObject(name);

            if (object
                    instanceof PDImageXObject) {
                count++;
            }
        }

        return count;
    }
}