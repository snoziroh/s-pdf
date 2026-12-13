package vn.fisca.pdf.docx;

import vn.fisca.pdf.docx.DocxModel.Align;
import vn.fisca.pdf.docx.DocxModel.Block;
import vn.fisca.pdf.docx.DocxModel.Media;
import vn.fisca.pdf.docx.DocxModel.Paragraph;
import vn.fisca.pdf.docx.DocxModel.Picture;
import vn.fisca.pdf.docx.DocxModel.Run;
import vn.fisca.pdf.docx.DocxModel.Table;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Writes a {@link DocxModel} as a WordprocessingML package (ECMA-376), by hand: no POI. */
final class DocxWriter {

    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n";
    /** 1980-01-01, the earliest zip time: output does not depend on the clock. */
    private static final long ZIP_TIME = 315532800000L + 12 * 3600 * 1000L;

    private final DocxModel model;
    private int drawingId;

    private DocxWriter(DocxModel model) {
        this.model = model;
    }

    static byte[] write(DocxModel model) {
        return new DocxWriter(model).zip();
    }

    private byte[] zip() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            put(zip, "[Content_Types].xml", contentTypes());
            put(zip, "_rels/.rels", XML + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                    + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                    + "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties\" Target=\"docProps/app.xml\"/>"
                    + "</Relationships>");
            put(zip, "docProps/core.xml", core());
            put(zip, "docProps/app.xml", XML + "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\">"
                    + "<Application>Fisca PDF</Application></Properties>");
            put(zip, "word/_rels/document.xml.rels", documentRels());
            put(zip, "word/styles.xml", styles());
            put(zip, "word/settings.xml", XML + "<w:settings xmlns:w=\"" + W + "\"><w:defaultTabStop w:val=\"720\"/>"
                    + "<w:compat><w:compatSetting w:name=\"compatibilityMode\" w:uri=\"http://schemas.microsoft.com/office/word\" w:val=\"15\"/></w:compat>"
                    + "</w:settings>");
            put(zip, "word/document.xml", document());
            for (int i = 0; i < model.media.size(); i++) {
                Media media = model.media.get(i);
                ZipEntry entry = new ZipEntry("word/media/" + mediaName(i, media));
                entry.setTime(ZIP_TIME);
                zip.putNextEntry(entry);
                zip.write(media.data());
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(ZIP_TIME);
        zip.putNextEntry(entry);
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String mediaName(int index, Media media) {
        return "image" + (index + 1) + (media.jpeg() ? ".jpeg" : ".png");
    }

    private String contentTypes() {
        return XML + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Default Extension=\"png\" ContentType=\"image/png\"/>"
                + "<Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/>"
                + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                + "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>"
                + "<Override PartName=\"/word/settings.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml\"/>"
                + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>"
                + "<Override PartName=\"/docProps/app.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>"
                + "</Types>";
    }

    private String core() {
        StringBuilder xml = new StringBuilder(XML).append("<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\""
                + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\">");
        if (model.title != null && !model.title.isBlank()) {
            xml.append("<dc:title>").append(escape(model.title)).append("</dc:title>");
        }
        return xml.append("</cp:coreProperties>").toString();
    }

    private String documentRels() {
        StringBuilder xml = new StringBuilder(XML)
                .append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
                .append("<Relationship Id=\"rIdStyles\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>")
                .append("<Relationship Id=\"rIdSettings\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/settings\" Target=\"settings.xml\"/>");
        for (int i = 0; i < model.media.size(); i++) {
            xml.append("<Relationship Id=\"rIdImg").append(i + 1)
                    .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/")
                    .append(mediaName(i, model.media.get(i))).append("\"/>");
        }
        return xml.append("</Relationships>").toString();
    }

    private static String styles() {
        return XML + "<w:styles xmlns:w=\"" + W + "\">"
                + "<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Arial\" w:hAnsi=\"Arial\" w:cs=\"Arial\" w:eastAsia=\"Arial\"/>"
                + "<w:sz w:val=\"22\"/><w:szCs w:val=\"22\"/><w:lang w:val=\"vi-VN\"/></w:rPr></w:rPrDefault>"
                + "<w:pPrDefault><w:pPr><w:spacing w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>"
                + "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Heading1\"><w:name w:val=\"heading 1\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:next w:val=\"Normal\"/><w:qFormat/><w:pPr><w:keepNext/><w:outlineLvl w:val=\"0\"/></w:pPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Heading2\"><w:name w:val=\"heading 2\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:next w:val=\"Normal\"/><w:qFormat/><w:pPr><w:keepNext/><w:outlineLvl w:val=\"1\"/></w:pPr></w:style>"
                + "<w:style w:type=\"character\" w:default=\"1\" w:styleId=\"DefaultParagraphFont\"><w:name w:val=\"Default Paragraph Font\"/></w:style>"
                + "<w:style w:type=\"table\" w:default=\"1\" w:styleId=\"TableNormal\"><w:name w:val=\"Normal Table\"/>"
                + "<w:tblPr><w:tblInd w:w=\"0\" w:type=\"dxa\"/><w:tblCellMar><w:top w:w=\"0\" w:type=\"dxa\"/>"
                + "<w:left w:w=\"108\" w:type=\"dxa\"/><w:bottom w:w=\"0\" w:type=\"dxa\"/><w:right w:w=\"108\" w:type=\"dxa\"/>"
                + "</w:tblCellMar></w:tblPr></w:style>"
                + "<w:style w:type=\"table\" w:styleId=\"TableGrid\"><w:name w:val=\"Table Grid\"/><w:basedOn w:val=\"TableNormal\"/>"
                + "<w:tblPr><w:tblBorders>"
                + border("top") + border("left") + border("bottom") + border("right") + border("insideH") + border("insideV")
                + "</w:tblBorders></w:tblPr></w:style>"
                + "</w:styles>";
    }

    private static String border(String side) {
        return "<w:" + side + " w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"A6A6A6\"/>";
    }

    // -- body ------------------------------------------------------------------------------------------------------

    private String document() {
        StringBuilder xml = new StringBuilder(64 * 1024).append(XML)
                .append("<w:document xmlns:w=\"").append(W).append("\" xmlns:r=\"").append(R)
                .append("\" xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\"")
                .append(" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"")
                .append(" xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><w:body>");
        for (Block block : model.blocks) {
            if (block instanceof Paragraph paragraph) {
                paragraph(xml, paragraph);
            } else if (block instanceof Picture picture) {
                picture(xml, picture);
            } else if (block instanceof Table table) {
                table(xml, table);
            }
        }
        // A section must not end with a table; an empty paragraph also gives the user a place to type.
        xml.append("<w:p/>");
        xml.append("<w:sectPr><w:pgSz w:w=\"").append(twips(model.pageWidth)).append("\" w:h=\"")
                .append(twips(model.pageHeight)).append("\"");
        if (model.pageWidth > model.pageHeight) {
            xml.append(" w:orient=\"landscape\"");
        }
        xml.append("/><w:pgMar w:top=\"").append(twips(model.marginTop)).append("\" w:right=\"")
                .append(twips(model.marginRight)).append("\" w:bottom=\"").append(twips(model.marginBottom))
                .append("\" w:left=\"").append(twips(model.marginLeft))
                .append("\" w:header=\"360\" w:footer=\"360\" w:gutter=\"0\"/></w:sectPr>");
        return xml.append("</w:body></w:document>").toString();
    }

    private void paragraph(StringBuilder xml, Paragraph p) {
        xml.append("<w:p><w:pPr>");
        if (p.headingLevel > 0) {
            xml.append("<w:pStyle w:val=\"Heading").append(Math.min(2, p.headingLevel)).append("\"/>");
        }
        if (p.pageBreakBefore) {
            xml.append("<w:pageBreakBefore/>");
        }
        if (!p.tabStops.isEmpty()) {
            xml.append("<w:tabs>");
            for (double stop : p.tabStops) {
                xml.append("<w:tab w:val=\"left\" w:pos=\"").append(twips(stop)).append("\"/>");
            }
            xml.append("</w:tabs>");
        }
        xml.append("<w:spacing w:before=\"").append(twips(Math.max(0, p.spaceBefore))).append("\" w:after=\"0\"");
        if (p.lineFactor > 0) {
            xml.append(" w:line=\"").append(Math.round(p.lineFactor * 240)).append("\" w:lineRule=\"auto\"");
        }
        xml.append("/>");
        if (Math.abs(p.indentLeft) >= 0.5 || Math.abs(p.firstLine) >= 0.5) {
            xml.append("<w:ind w:left=\"").append(twips(p.indentLeft)).append("\"");
            if (p.firstLine >= 0.5) {
                xml.append(" w:firstLine=\"").append(twips(p.firstLine)).append("\"");
            } else if (p.firstLine <= -0.5) {
                xml.append(" w:hanging=\"").append(twips(-p.firstLine)).append("\"");
            }
            xml.append("/>");
        }
        if (p.align != Align.LEFT) {
            xml.append("<w:jc w:val=\"").append(p.align.name().toLowerCase(Locale.ROOT)).append("\"/>");
        }
        if (p.markSize > 0) {
            xml.append("<w:rPr><w:sz w:val=\"").append(halfPoints(p.markSize)).append("\"/><w:szCs w:val=\"")
                    .append(halfPoints(p.markSize)).append("\"/></w:rPr>");
        }
        xml.append("</w:pPr>");
        for (Run run : p.runs) {
            run(xml, run);
        }
        xml.append("</w:p>");
    }

    private static void run(StringBuilder xml, Run run) {
        if (run.tab()) {
            xml.append("<w:r><w:tab/></w:r>");
            return;
        }
        xml.append("<w:r><w:rPr>");
        if (run.font() != null) {
            String font = escape(run.font());
            xml.append("<w:rFonts w:ascii=\"").append(font).append("\" w:hAnsi=\"").append(font)
                    .append("\" w:cs=\"").append(font).append("\" w:eastAsia=\"").append(font).append("\"/>");
        }
        if (run.bold()) {
            xml.append("<w:b/><w:bCs/>");
        }
        if (run.italic()) {
            xml.append("<w:i/><w:iCs/>");
        }
        if ((run.rgb() & 0xFFFFFF) != 0) {
            xml.append("<w:color w:val=\"").append(String.format(Locale.ROOT, "%06X", run.rgb() & 0xFFFFFF)).append("\"/>");
        }
        if (run.size() > 0) {
            int half = halfPoints(run.size());
            xml.append("<w:sz w:val=\"").append(half).append("\"/><w:szCs w:val=\"").append(half).append("\"/>");
        }
        xml.append("</w:rPr><w:t xml:space=\"preserve\">").append(escape(run.text())).append("</w:t></w:r>");
    }

    private void picture(StringBuilder xml, Picture picture) {
        Paragraph holder = new Paragraph();
        holder.align = picture.align();
        holder.indentLeft = picture.indentLeft();
        holder.spaceBefore = picture.spaceBefore();
        holder.pageBreakBefore = picture.pageBreakBefore();
        String start = paragraphOpen(holder);
        xml.append(start);
        int id = ++drawingId;
        long cx = emu(picture.width());
        long cy = emu(picture.height());
        String name = mediaName(picture.media(), model.media.get(picture.media()));
        xml.append("<w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">")
                .append("<wp:extent cx=\"").append(cx).append("\" cy=\"").append(cy).append("\"/>")
                .append("<wp:docPr id=\"").append(id).append("\" name=\"Picture ").append(id).append("\"/>")
                .append("<wp:cNvGraphicFramePr><a:graphicFrameLocks noChangeAspect=\"1\"/></wp:cNvGraphicFramePr>")
                .append("<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">")
                .append("<pic:pic><pic:nvPicPr><pic:cNvPr id=\"").append(id).append("\" name=\"").append(name)
                .append("\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed=\"rIdImg")
                .append(picture.media() + 1).append("\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>")
                .append("<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"").append(cx).append("\" cy=\"")
                .append(cy).append("\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr>")
                .append("</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>");
    }

    private String paragraphOpen(Paragraph p) {
        StringBuilder xml = new StringBuilder();
        paragraph(xml, p);
        return xml.substring(0, xml.length() - "</w:p>".length());
    }

    private void table(StringBuilder xml, Table table) {
        if (table.pageBreakBefore) {
            Paragraph spacer = new Paragraph();
            spacer.pageBreakBefore = true;
            spacer.markSize = 1;
            paragraph(xml, spacer);
        } else if (table.spaceBefore >= 2) {
            Paragraph spacer = new Paragraph();
            spacer.markSize = Math.min(24, table.spaceBefore * 0.8);
            paragraph(xml, spacer);
        }
        xml.append("<w:tbl><w:tblPr><w:tblStyle w:val=\"TableGrid\"/><w:tblW w:w=\"0\" w:type=\"auto\"/>");
        if (table.indentLeft >= 0.5) {
            xml.append("<w:tblInd w:w=\"").append(twips(table.indentLeft)).append("\" w:type=\"dxa\"/>");
        }
        xml.append("<w:tblLayout w:type=\"fixed\"/><w:tblLook w:val=\"04A0\" w:firstRow=\"1\" w:lastRow=\"0\" w:firstColumn=\"1\" w:lastColumn=\"0\" w:noHBand=\"0\" w:noVBand=\"1\"/></w:tblPr><w:tblGrid>");
        for (double width : table.columnWidths) {
            xml.append("<w:gridCol w:w=\"").append(twips(width)).append("\"/>");
        }
        xml.append("</w:tblGrid>");
        for (List<Paragraph> row : table.rows) {
            xml.append("<w:tr>");
            for (int c = 0; c < table.columnWidths.size(); c++) {
                xml.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(twips(table.columnWidths.get(c)))
                        .append("\" w:type=\"dxa\"/></w:tcPr>");
                Paragraph cell = c < row.size() ? row.get(c) : null;
                if (cell == null) {
                    xml.append("<w:p/>");
                } else {
                    paragraph(xml, cell);
                }
                xml.append("</w:tc>");
            }
            xml.append("</w:tr>");
        }
        xml.append("</w:tbl>");
    }

    // -- units and text ---------------------------------------------------------------------------------------------

    static long twips(double points) {
        return Math.round(points * 20);
    }

    static int halfPoints(double points) {
        return (int) Math.max(2, Math.min(3276, Math.round(points * 2)));
    }

    static long emu(double points) {
        return Math.max(1, Math.round(points * 12700));
    }

    /** XML text and attribute escaping; characters XML 1.0 cannot carry are dropped. */
    static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            switch (cp) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                default -> {
                    boolean legal = cp == 0x9 || cp == 0xA || cp == 0xD || cp >= 0x20 && cp <= 0xD7FF
                            || cp >= 0xE000 && cp <= 0xFFFD || cp >= 0x10000 && cp <= 0x10FFFF;
                    if (legal) {
                        out.appendCodePoint(cp);
                    }
                }
            }
        }
        return out.toString();
    }
}
