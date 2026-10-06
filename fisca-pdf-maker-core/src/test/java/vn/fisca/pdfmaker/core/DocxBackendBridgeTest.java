package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.*;
import org.apache.poi.util.Units;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.*;
import vn.fisca.pdfmaker.api.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import javax.imageio.ImageIO;
import static org.assertj.core.api.Assertions.*;

class DocxBackendBridgeTest {
    @Test void sharedFiscaRendererKeepsConcurrentDocumentResourcesIndependent() throws Exception {
        byte[] source=Files.readAllBytes(DocxBackendParityTest.BASELINE.resolve("composite.docx"));
        var renderer=FiscaPdfMaker.builder().bundledFonts(true).systemFonts(false).downloadFonts(false).backend(PdfBackendType.FISCA).build();
        var request=RenderRequest.builder(InputDocument.of(source,"composite.docx")).build();
        var expected=renderer.render(request);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var futures=new java.util.ArrayList<java.util.concurrent.Future<RenderResult>>();
            for(int i=0;i<8;i++) futures.add(pool.submit(()->renderer.render(request)));
            for(var future:futures) {
                var result=future.get(30,java.util.concurrent.TimeUnit.SECONDS);
                assertThat(result.output()).isEqualTo(expected.output());
                assertThat(result.metadata().pageCount()).isEqualTo(expected.metadata().pageCount());
            }
        }
    }

    @Test void unicodeFallbackAndMixedStylesUseTheSameLayout() throws Exception {
        Files.createDirectories(DocxBackendParityTest.OUTPUT);
        byte[] source;
        try(var doc=new XWPFDocument();var out=new ByteArrayOutputStream()) {
            for(var alignment:ParagraphAlignment.values()) {
                if(alignment!=ParagraphAlignment.LEFT && alignment!=ParagraphAlignment.CENTER
                        && alignment!=ParagraphAlignment.RIGHT && alignment!=ParagraphAlignment.BOTH) continue;
                var p=doc.createParagraph();p.setAlignment(alignment);p.setIndentationLeft(240);
                var run=p.createRun();run.setFontFamily("Calibri");run.setFontSize(12);
                run.setText("ASCII Tiếng Việt → ☐ \uD83D\uDE00 ");
                var styled=p.createRun();styled.setFontFamily("Times New Roman");styled.setBold(true);styled.setItalic(true);
                styled.setFontSize(16);styled.setCharacterSpacing(15);styled.setText("Văn bản nhiều font và định dạng");
            }
            var missing=doc.createParagraph().createRun();missing.setText("Thiếu glyph: \uDBFF\uDFFF");
            doc.write(out);source=out.toByteArray();
        }
        BufferedImage oracle=null;
        for(var type:PdfBackendType.values()) {
            var renderer=FiscaPdfMaker.builder().bundledFonts(true).systemFonts(false).downloadFonts(false).backend(type).build();
            var result=renderer.render(RenderRequest.builder(InputDocument.of(source,"unicode.docx")).build());
            assertThat(result.warnings()).anyMatch(w->w.code().equals("DOCX_MISSING_GLYPHS_REPLACED"));
            try(var pdf=Loader.loadPDF(result.output())) {
                assertThat(new PDFTextStripper().getText(pdf)).contains("Tiếng Việt → ☐ \uD83D\uDE00", "Thiếu glyph: ?", "Văn bản nhiều font");
                var image=new PDFRenderer(pdf).renderImageWithDPI(0,96);
                if(oracle==null) oracle=image;else assertThat(DocxBackendParityTest.compare(oracle,image)).containsOnly(0);
            }
            Files.write(DocxBackendParityTest.OUTPUT.resolve("docx-vietnamese-"+type.name().toLowerCase()+".pdf"),result.output());
        }
    }

    @Test void imagesPreserveTransparencyAndJpegBytes() throws Exception {
        var rgba=new BufferedImage(20,20,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<20;y++) for(int x=0;x<20;x++) rgba.setRGB(x,y,x<10?0x80FF0000:0x000000FF);
        var png=new ByteArrayOutputStream(); ImageIO.write(rgba,"png",png);
        var rgb=new BufferedImage(20,20,BufferedImage.TYPE_INT_RGB);
        var g=rgb.createGraphics(); g.setColor(java.awt.Color.GREEN);g.fillRect(0,0,20,20);g.dispose();
        var jpeg=new ByteArrayOutputStream();ImageIO.write(rgb,"jpeg",jpeg);
        byte[] source;
        try(var doc=new XWPFDocument();var out=new ByteArrayOutputStream()) {
            var run=doc.createParagraph().createRun();
            run.addPicture(new ByteArrayInputStream(png.toByteArray()),Document.PICTURE_TYPE_PNG,"alpha.png",Units.toEMU(80),Units.toEMU(80));
            run.addPicture(new ByteArrayInputStream(jpeg.toByteArray()),Document.PICTURE_TYPE_JPEG,"photo.jpg",Units.toEMU(80),Units.toEMU(80));
            doc.write(out);source=out.toByteArray();
        }
        BufferedImage oracle=null;
        for(var type:PdfBackendType.values()) {
            var renderer=FiscaPdfMaker.builder().systemFonts(false).downloadFonts(false).backend(type).build();
            byte[] output=renderer.render(RenderRequest.builder(InputDocument.of(source,"images.docx")).build()).output();
            Files.createDirectories(DocxBackendParityTest.OUTPUT);
            Files.write(DocxBackendParityTest.OUTPUT.resolve("docx-images-"+type.name().toLowerCase()+".pdf"),output);
            try(var pdf=Loader.loadPDF(output)) {
                int masks=0,jpegs=0;
                for(var name:pdf.getPage(0).getResources().getXObjectNames()) {
                    var image=(PDImageXObject)pdf.getPage(0).getResources().getXObject(name);
                    assertThat(image.getWidth()).isEqualTo(20);assertThat(image.getHeight()).isEqualTo(20);
                    if(image.getCOSObject().containsKey(COSName.SMASK)) {
                        masks++;
                        var decoded=image.getImage();
                        assertThat(decoded.getRGB(2,2)>>>24).isEqualTo(128);
                        assertThat(decoded.getRGB(15,2)>>>24).isZero();
                    }
                    if(COSName.DCT_DECODE.equals(image.getCOSObject().getDictionaryObject(COSName.FILTER))) {
                        jpegs++;
                        try(var raw=image.getCOSObject().createRawInputStream()) { assertThat(raw.readAllBytes()).isEqualTo(jpeg.toByteArray()); }
                    }
                }
                assertThat(masks).isEqualTo(1);assertThat(jpegs).isEqualTo(1);
                var bitmap=new PDFRenderer(pdf).renderImageWithDPI(0,96);
                if(oracle==null) oracle=bitmap;else assertThat(DocxBackendParityTest.compare(oracle,bitmap)).containsOnly(0);
            }
        }
    }

    @Test void fontsAreDeduplicatedPerDocumentAndCoverageUsesFontEngine() throws Exception {
        byte[] bytes=Files.readAllBytes(Path.of("../fixtures/corpus/fonts/NotoSans-Regular.ttf"));
        for(var type:PdfBackendType.values()) {
            var backend=PdfBackendFactory.create(type);
            try(var a=backend.createDocument();var b=backend.createDocument()) {
                var fa=a.embedDocumentFont(bytes);
                assertThat(a.embedDocumentFont(bytes.clone())).isSameAs(fa);
                assertThat(b.embedDocumentFont(bytes)).isNotSameAs(fa);
                var library=FontLibrary.fixed(NotoSansFontSet.regularOnly(bytes));
                try(var kit=RenderFontKit.load(a,library)) {
                    var font=kit.regular();
                    assertThat(font.face().supportsText("ASCII Tiếng Việt ộ ắ")).isTrue();
                    assertThat(kit.printable("\uD83D\uDE00",font)).isEqualTo("?");
                    assertThat(kit.missingGlyphWarning("MISSING","DOCX")).isNotNull();
                }
                var c=a.addPage(200,200).canvas();
                c.beginText();c.setFont(fa,12);c.moveText(10,100);c.showText("Tiếng Việt");c.endText();
                assertThatThrownBy(()->b.addPage(200,200).canvas().setFont(fa,12)).isInstanceOf(IllegalArgumentException.class);
                var out=new ByteArrayOutputStream();a.write(out);
                try(var pdf=Loader.loadPDF(out.toByteArray())) { assertThat(new PDFTextStripper().getText(pdf)).contains("Tiếng Việt"); }
            }
        }
    }

    @Test void docxAndFontBridgeHaveNoPdfboxImports() throws Exception {
        var root=Path.of("src/main/java/vn/fisca/pdfmaker/core");
        try(var files=Files.list(root)) {
            for(var file:files.filter(p->p.getFileName().toString().startsWith("Docx")
                    || java.util.Set.of("DefaultDocumentRenderer.java","RenderFontKit.java","RenderFontResource.java","RenderImages.java","FontProgram.java","FontLibrary.java","FontCatalog.java","GoogleFontsDownloader.java").contains(p.getFileName().toString())).toList()) {
                assertThat(Files.readString(file)).as(file.toString()).doesNotContain("org.apache.pdfbox", "org.apache.fontbox", "PdfFontKit", "PdfImages");
            }
        }
    }

    @Test void transformOrderAndCoordinatesMatchBothBackends() throws Exception {
        var m=TransformMatrix.translation(100,200).multiply(TransformMatrix.rotation(Math.PI/2)).multiply(TransformMatrix.scale(2,3));
        assertThat(m.e()).isEqualTo(100);assertThat(m.f()).isEqualTo(200);
        assertThat(m.b()).isCloseTo(2,within(1e-12));assertThat(m.c()).isCloseTo(-3,within(1e-12));
        BufferedImage expected=null;
        for(var type:PdfBackendType.values()) try(var doc=PdfBackendFactory.create(type).createDocument()) {
            var c=doc.addPage(100,100).canvas();
            c.setFillColor(PdfColor.rgb(1,0,0));c.rectangle(10,20,30,40);c.fill();
            c.saveState();c.transform(TransformMatrix.translation(80,10).multiply(TransformMatrix.rotation(Math.PI/2)));
            c.setFillColor(PdfColor.rgb(0,0,1));c.moveTo(0,0);c.curveTo(10,0,10,10,0,10);c.closePath();c.fillAndStroke();c.restoreState();
            var out=new ByteArrayOutputStream();doc.write(out);
            try(var pdf=Loader.loadPDF(out.toByteArray())) {
                var image=new PDFRenderer(pdf).renderImageWithDPI(0,72);
                assertThat(image.getRGB(20,50)&0xFFFFFF).isEqualTo(0xFF0000);
                assertThat(image.getRGB(20,10)&0xFFFFFF).isEqualTo(0xFFFFFF);
                if(expected==null) expected=image;else assertThat(DocxBackendParityTest.compare(expected,image)).containsOnly(0);
            }
        }
    }
}
