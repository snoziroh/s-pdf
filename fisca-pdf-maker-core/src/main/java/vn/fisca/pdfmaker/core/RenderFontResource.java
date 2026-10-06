package vn.fisca.pdfmaker.core;

import vn.fisca.font.FontFace;
import vn.fisca.pdf.backend.PdfFont;

/** Layout metrics are independent of the per-document embedded PDF handle. */
record RenderFontResource(FontFace face, PdfFont pdfFont) {}
