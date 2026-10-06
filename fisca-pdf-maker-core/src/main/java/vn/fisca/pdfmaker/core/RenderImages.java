package vn.fisca.pdfmaker.core;

import vn.fisca.pdf.backend.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.*;

/** Decode once per document (DocxCanvas caches by bytes), preserve alpha and original JPEG data. */
final class RenderImages {
    private RenderImages() {}
    static PdfImage create(PdfDocumentHandle document, byte[] bytes, String name) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Unsupported image: " + name);
            var reader = readers.next();
            try {
                reader.setInput(input);
                int width=reader.getWidth(0), height=reader.getHeight(0);
                String format=reader.getFormatName();
                if (format.equalsIgnoreCase("JPEG")) {
                    // ImageReader's output may be RGB even when the source JPEG is CMYK.
                    // Pass through only 8-bit RGB/gray source data; other encodings go through ImageIO.
                    int components=jpegComponents(bytes);
                    if (components==1 || components==3) return document.createJpegImage(width,height,components,bytes);
                }
                long pixels=(long)width*height;
                if (pixels>Integer.MAX_VALUE/3) throw new IOException("Image too large: " + name);
                var image=reader.read(0);
                byte[] rgb=new byte[width*3];
                byte[] alpha=image.getColorModel().hasAlpha()?new byte[width]:null;
                int[] row=new int[width];
                var colour=new ByteArrayOutputStream();
                var mask=new ByteArrayOutputStream();
                try (var colourStream=new java.util.zip.DeflaterOutputStream(colour);
                     var maskStream=new java.util.zip.DeflaterOutputStream(mask)) {
                    for (int y=0;y<height;y++) {
                        RenderBudget.checkpoint();
                        image.getRGB(0,y,width,1,row,0,width);
                        for (int x=0;x<width;x++) {
                            int argb=row[x];
                            rgb[x*3]=(byte)(argb>>16); rgb[x*3+1]=(byte)(argb>>8); rgb[x*3+2]=(byte)argb;
                            if (alpha!=null) alpha[x]=(byte)(argb>>>24);
                        }
                        colourStream.write(rgb);
                        if (alpha!=null) maskStream.write(alpha);
                    }
                }
                return document.createFlateImage(width,height,colour.toByteArray(),alpha==null?null:mask.toByteArray());
            } finally { reader.dispose(); }
        }
    }

    private static int jpegComponents(byte[] bytes) {
        int offset=2;
        while (offset+3<bytes.length) {
            if ((bytes[offset++]&255)!=255) return 0;
            while (offset<bytes.length && (bytes[offset]&255)==255) offset++;
            if (offset>=bytes.length) return 0;
            int marker=bytes[offset++]&255;
            if (marker==0xDA || marker==0xD9) return 0;
            if (marker==0x01 || marker>=0xD0 && marker<=0xD7) continue;
            if (offset+2>bytes.length) return 0;
            int length=((bytes[offset]&255)<<8)|(bytes[offset+1]&255);
            if (length<2 || length>bytes.length-offset) return 0;
            boolean frame=marker>=0xC0 && marker<=0xCF && marker!=0xC4 && marker!=0xC8 && marker!=0xCC;
            if (frame) return length>=8 && (bytes[offset+2]&255)==8 ? bytes[offset+7]&255 : 0;
            offset+=length;
        }
        return 0;
    }
}
