package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Word writes the built-in "Table Grid" style with a {@code w:tblPr}, whose
 * schema type is absent from poi-ooxml-lite.
 */
class DocxWordTableStyleE2eTest {

    private static final String W =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    @Test
    void rendersTableUsingWordTableGridStyle() throws Exception {
        RenderResult result = FiscaPdfMaker.createRenderer().render(
                RenderRequest.builder(InputDocument.of(docx())).build()
        );

        assertThat(result.metadata().pageCount()).isEqualTo(1);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(new PDFTextStripper().getText(pdf)
                    .replaceAll("\\s+", " "))
                    .contains("Kinh nghiệm", "Công ty Fisca", "2024 – nay");
        }
    }

    private static byte[] docx() throws IOException {
        String contentTypes = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                <Default Extension="xml" ContentType="application/xml"/>
                <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
                </Types>""";
        String rootRels = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>""";
        String documentRels = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                </Relationships>""";
        String styles = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:styles xmlns:w="%s">
                <w:style w:type="table" w:default="1" w:styleId="TableNormal">
                <w:name w:val="Normal Table"/>
                <w:tblPr><w:tblInd w:w="0" w:type="dxa"/><w:tblCellMar>
                <w:left w:w="108" w:type="dxa"/><w:right w:w="108" w:type="dxa"/>
                </w:tblCellMar></w:tblPr>
                </w:style>
                <w:style w:type="table" w:styleId="TableGrid">
                <w:name w:val="Table Grid"/><w:basedOn w:val="TableNormal"/>
                <w:tblPr><w:tblBorders>
                <w:top w:val="single" w:sz="4" w:space="0" w:color="auto"/>
                <w:insideV w:val="single" w:sz="4" w:space="0" w:color="auto"/>
                </w:tblBorders></w:tblPr>
                </w:style>
                </w:styles>""".formatted(W);
        String document = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="%s"><w:body>
                <w:p><w:r><w:t>Kinh nghiệm</w:t></w:r></w:p>
                <w:tbl>
                <w:tblPr><w:tblStyle w:val="TableGrid"/><w:tblW w:w="0" w:type="auto"/></w:tblPr>
                <w:tblGrid><w:gridCol w:w="4500"/><w:gridCol w:w="4500"/></w:tblGrid>
                <w:tr>
                <w:tc><w:tcPr><w:tcW w:w="4500" w:type="dxa"/></w:tcPr><w:p><w:r><w:t>Công ty Fisca</w:t></w:r></w:p></w:tc>
                <w:tc><w:tcPr><w:tcW w:w="4500" w:type="dxa"/></w:tcPr><w:p><w:r><w:t>2024 – nay</w:t></w:r></w:p></w:tc>
                </w:tr>
                </w:tbl>
                <w:p/>
                </w:body></w:document>""".formatted(W);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, String> part : Map.of(
                    "[Content_Types].xml", contentTypes,
                    "_rels/.rels", rootRels,
                    "word/_rels/document.xml.rels", documentRels,
                    "word/styles.xml", styles,
                    "word/document.xml", document
            ).entrySet()) {
                zip.putNextEntry(new ZipEntry(part.getKey()));
                zip.write(part.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }

        return bytes.toByteArray();
    }
}
