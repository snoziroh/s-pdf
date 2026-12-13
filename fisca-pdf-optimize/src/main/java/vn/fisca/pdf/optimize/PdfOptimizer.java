package vn.fisca.pdf.optimize;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfBoolean;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectObject;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.extract.DecodedImage;
import vn.fisca.pdf.extract.ImagePlacement;
import vn.fisca.pdf.extract.PageContent;
import vn.fisca.pdf.extract.PdfContentExtractor;
import vn.fisca.pdf.extract.PdfImageDecoder;
import vn.fisca.pdf.reader.PdfPartialDecode;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReadLimitExceededException;
import vn.fisca.pdf.reader.PdfReader;
import vn.fisca.pdf.reader.PdfVersion;
import vn.fisca.pdf.writer.PdfCompressedFileWriter;
import vn.fisca.pdf.writer.PdfObjectSerializer;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.plugins.jpeg.JPEGImageWriteParam;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Rewrites a PDF smaller. The object graph reachable from the trailer's /Root and /Info is copied, so unused objects
 * and old incremental revisions disappear; every stream the reader can decode is deflated again at the highest level
 * (keeping whichever of the old and new encoding is smaller); identical streams are merged; images drawn at more than
 * the target resolution are downsampled, and photographs re-encoded as JPEG, according to {@link OptimizeOptions};
 * non-stream objects go into compressed object streams with a cross-reference stream. Interactive forms,
 * annotations, outlines, structure trees and metadata are kept. Digital signatures cannot survive any rewrite: the
 * result says when the input had them.
 */
public final class PdfOptimizer {

    private static final Set<String> FULLY_RECOMPRESSIBLE_SKIP = Set.of("Metadata", "XRef", "ObjStm");

    /** A signed file is only rewritten (losing its signatures) when that saves at least this share of its size. */
    static final double SIGNED_MINIMUM_SAVING = 0.05;

    /** An image covering this share of a page is taken for a scanned page. */
    static final double SCAN_COVERAGE = 0.7;

    private PdfOptimizer() {
    }

    public static OptimizeResult optimize(byte[] pdf, OptimizeOptions options) {
        Objects.requireNonNull(pdf, "pdf");
        Objects.requireNonNull(options, "options");
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            Run run = new Run(document, options);
            byte[] output = run.write();
            boolean signed = run.signed();
            // Any change breaks a signature; for a few per cent it is better to keep the signed file as it is.
            if (output.length >= pdf.length
                    || signed && output.length > pdf.length * (1 - SIGNED_MINIMUM_SAVING)) {
                return new OptimizeResult(pdf, pdf.length, pdf.length, 0, 0, 0, true, signed);
            }
            return new OptimizeResult(output, pdf.length, output.length, run.downsampled, run.reencoded,
                    run.duplicates, false, signed);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final class Run {
        final PdfReadDocument document;
        final OptimizeOptions options;
        final PdfImageDecoder decoder;
        final Map<PdfIndirectReference, Double> minimumDpi = new HashMap<>();
        final Map<PdfIndirectReference, PdfDictionary> imageResources = new HashMap<>();
        final Set<PdfIndirectReference> scans = new HashSet<>();
        final Map<PdfIndirectReference, Boolean> trueTypeFonts = new HashMap<>();
        final Set<PdfIndirectReference> hintedFonts = new HashSet<>();
        int downsampled;
        int reencoded;
        int duplicates;

        Run(PdfReadDocument document, OptimizeOptions options) {
            this.document = document;
            this.options = options;
            this.decoder = new PdfImageDecoder(document);
        }

        boolean signed() {
            PdfObject acroForm = document.resolve(document.catalog().get("AcroForm"));
            if (acroForm instanceof PdfDictionary form
                    && document.resolve(form.get("SigFlags")) instanceof PdfNumber flags) {
                return (flags.value().intValue() & 1) != 0;
            }
            return false;
        }

        byte[] write() throws IOException {
            collectPlacements();
            PdfDictionary trailer = document.trailer();
            PdfObject rootValue = trailer.get("Root");
            PdfObject infoValue = trailer.get("Info");

            // 1. Reachable objects, in breadth-first order.
            LinkedHashMap<PdfIndirectReference, PdfObject> reachable = new LinkedHashMap<>();
            Deque<PdfIndirectReference> queue = new ArrayDeque<>();
            enqueue(rootValue, reachable, queue);
            enqueue(infoValue, reachable, queue);
            while (!queue.isEmpty()) {
                PdfIndirectReference reference = queue.poll();
                visitChildren(reachable.get(reference), reachable, queue);
            }
            if (options.slimFonts()) {
                collectTrueTypeFonts(reachable);
            }

            // 2. Transform streams and find duplicates among self-contained ones.
            Map<PdfIndirectReference, PdfObject> transformed = new LinkedHashMap<>();
            Map<String, PdfIndirectReference> byContent = new HashMap<>();
            Map<PdfIndirectReference, PdfIndirectReference> canonical = new HashMap<>();
            for (Map.Entry<PdfIndirectReference, PdfObject> entry : reachable.entrySet()) {
                PdfObject value = entry.getValue();
                if (value instanceof PdfStream stream) {
                    PdfStream optimized = transform(entry.getKey(), stream);
                    if (!containsReference(optimized.dictionary())) {
                        String key = digest(optimized);
                        PdfIndirectReference first = byContent.putIfAbsent(key, entry.getKey());
                        if (first != null) {
                            canonical.put(entry.getKey(), first);
                            duplicates++;
                            continue;
                        }
                    }
                    value = optimized;
                }
                transformed.put(entry.getKey(), value);
            }

            // 3. Number the survivors and rewrite references.
            Map<PdfIndirectReference, PdfIndirectReference> numbers = new HashMap<>();
            int next = 1;
            for (PdfIndirectReference reference : transformed.keySet()) {
                numbers.put(reference, new PdfIndirectReference(next++, 0));
            }
            for (Map.Entry<PdfIndirectReference, PdfIndirectReference> duplicate : canonical.entrySet()) {
                numbers.put(duplicate.getKey(), numbers.get(duplicate.getValue()));
            }
            List<PdfIndirectObject> objects = new ArrayList<>(transformed.size());
            for (Map.Entry<PdfIndirectReference, PdfObject> entry : transformed.entrySet()) {
                PdfObject rewritten = rewrite(entry.getValue(), numbers);
                if (rewritten instanceof PdfIndirectReference || rewritten == null) {
                    rewritten = PdfNull.INSTANCE;
                }
                objects.add(new PdfIndirectObject(numbers.get(entry.getKey()), rewritten));
            }
            PdfIndirectReference root = rootValue instanceof PdfIndirectReference r ? numbers.get(r) : null;
            if (root == null) {
                throw new IllegalStateException("The trailer has no indirect /Root");
            }
            PdfIndirectReference info = infoValue instanceof PdfIndirectReference r ? numbers.get(r) : null;
            PdfArray id = document.resolve(trailer.get("ID")) instanceof PdfArray array && array.size() == 2
                    ? array : null;
            PdfVersion version = document.version();
            String header = version.compareTo(new PdfVersion(1, 5)) < 0 ? "1.5" : version.toString();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PdfCompressedFileWriter.write(objects, root, info, id, header, out);
            return out.toByteArray();
        }

        private void collectPlacements() {
            PdfContentExtractor extractor = new PdfContentExtractor(document);
            for (int i = 0; i < document.pageCount(); i++) {
                PageContent page;
                try {
                    page = extractor.page(i);
                } catch (PdfReadLimitExceededException e) {
                    throw e;
                } catch (RuntimeException e) {
                    continue; // a page we cannot interpret: its images are only recompressed losslessly
                }
                for (ImagePlacement placement : page.images()) {
                    if (placement.reference() == null) {
                        continue;
                    }
                    double dpi = placement.effectiveDpi();
                    if (dpi > 0) {
                        minimumDpi.merge(placement.reference(), dpi, Math::min);
                    }
                    imageResources.putIfAbsent(placement.reference(), placement.resources());
                    if (coverage(placement, page) >= SCAN_COVERAGE) {
                        scans.add(placement.reference());
                    }
                }
            }
        }

        // -- graph walking ------------------------------------------------------------------------------------------

        /** The share of the page area the image covers, clipped to the page. */
        private static double coverage(ImagePlacement placement, PageContent page) {
            double pageArea = page.width() * page.height();
            if (!(pageArea > 0)) {
                return 0;
            }
            double w = Math.min(placement.x() + placement.width(), page.width()) - Math.max(placement.x(), 0);
            double h = Math.min(placement.y() + placement.height(), page.height()) - Math.max(placement.y(), 0);
            return w > 0 && h > 0 ? w * h / pageArea : 0;
        }

        /**
         * Embedded TrueType programs (/FontFile2) by reference: true when a CIDFontType2 uses it (glyph names are
         * then never looked up), false when a simple TrueType font does.
         */
        private void collectTrueTypeFonts(Map<PdfIndirectReference, PdfObject> reachable) {
            for (PdfObject value : reachable.values()) {
                if (!(value instanceof PdfDictionary font)
                        || !(font.get("Type") instanceof PdfName type) || !type.value().equals("Font")
                        || !(font.get("Subtype") instanceof PdfName subtype)) {
                    continue;
                }
                boolean cid = subtype.value().equals("CIDFontType2");
                if (!cid && !subtype.value().equals("TrueType")) {
                    continue;
                }
                if (document.resolve(font.get("FontDescriptor")) instanceof PdfDictionary descriptor
                        && descriptor.get("FontFile2") instanceof PdfIndirectReference program) {
                    if (TrueTypeSlimmer.needsHinting(name(descriptor.get("FontName")))
                            || TrueTypeSlimmer.needsHinting(name(font.get("BaseFont")))) {
                        hintedFonts.add(program);
                    }
                    trueTypeFonts.merge(program, cid, (a, b) -> a && b);
                }
            }
        }

        private String name(PdfObject value) {
            return document.resolve(value) instanceof PdfName name ? name.value() : "";
        }

        private void enqueue(PdfObject value, Map<PdfIndirectReference, PdfObject> reachable,
                             Deque<PdfIndirectReference> queue) {
            if (value instanceof PdfIndirectReference reference && !reachable.containsKey(reference)) {
                PdfObject resolved;
                try {
                    resolved = document.resolve(reference);
                } catch (PdfReadLimitExceededException e) {
                    throw e;
                } catch (RuntimeException e) {
                    resolved = PdfNull.INSTANCE;
                }
                if (resolved == null || resolved == PdfNull.INSTANCE) {
                    return; // rewritten to null
                }
                reachable.put(reference, resolved);
                queue.add(reference);
            } else if (value instanceof PdfDictionary || value instanceof PdfArray || value instanceof PdfStream) {
                visitChildren(value, reachable, queue);
            }
        }

        private void visitChildren(PdfObject value, Map<PdfIndirectReference, PdfObject> reachable,
                                   Deque<PdfIndirectReference> queue) {
            if (value instanceof PdfStream stream) {
                visitChildren(stream.dictionary(), reachable, queue);
            } else if (value instanceof PdfDictionary dictionary) {
                for (Map.Entry<PdfName, PdfObject> entry : filtered(dictionary).entries().entrySet()) {
                    enqueue(entry.getValue(), reachable, queue);
                }
            } else if (value instanceof PdfArray array) {
                for (PdfObject item : array.items()) {
                    enqueue(item, reachable, queue);
                }
            }
        }

        /** Drops private application data and page thumbnails when asked to; never anything needed to render. */
        private PdfDictionary filtered(PdfDictionary dictionary) {
            if (!options.removePrivateData()) {
                return dictionary;
            }
            boolean page = dictionary.get("Type") instanceof PdfName type && type.value().equals("Page");
            if (dictionary.get("PieceInfo") == null && !(page && dictionary.get("Thumb") != null)) {
                return dictionary;
            }
            PdfDictionary.Builder builder = dictionary.toBuilder().remove("PieceInfo");
            if (page) {
                builder.remove("Thumb");
            }
            return builder.build();
        }

        private PdfObject rewrite(PdfObject value, Map<PdfIndirectReference, PdfIndirectReference> numbers) {
            if (value instanceof PdfIndirectReference reference) {
                PdfIndirectReference mapped = numbers.get(reference);
                return mapped == null ? PdfNull.INSTANCE : mapped;
            }
            if (value instanceof PdfDictionary dictionary) {
                PdfDictionary.Builder builder = PdfDictionary.builder();
                for (Map.Entry<PdfName, PdfObject> entry : filtered(dictionary).entries().entrySet()) {
                    if (entry.getKey().value().equals("Length")) {
                        continue;
                    }
                    builder.put(entry.getKey(), rewrite(entry.getValue(), numbers));
                }
                return builder.build();
            }
            if (value instanceof PdfArray array) {
                List<PdfObject> items = new ArrayList<>(array.size());
                for (PdfObject item : array.items()) {
                    items.add(rewrite(item, numbers));
                }
                return new PdfArray(items);
            }
            if (value instanceof PdfStream stream) {
                PdfDictionary dictionary = (PdfDictionary) rewrite(stream.dictionary(), numbers);
                return stream.withDictionary(dictionary);
            }
            return value;
        }

        private static boolean containsReference(PdfObject value) {
            if (value instanceof PdfIndirectReference) {
                return true;
            }
            if (value instanceof PdfDictionary dictionary) {
                for (PdfObject item : dictionary.entries().values()) {
                    if (containsReference(item)) {
                        return true;
                    }
                }
            } else if (value instanceof PdfArray array) {
                for (PdfObject item : array.items()) {
                    if (containsReference(item)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static String digest(PdfStream stream) {
            try {
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                sha.update(PdfObjectSerializer.toBytes(stream.dictionary()));
                sha.update((byte) 0);
                sha.update(stream.data());
                return java.util.HexFormat.of().formatHex(sha.digest());
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        // -- streams -------------------------------------------------------------------------------------------------

        /** The smallest acceptable encoding of a stream; its dictionary never carries /Length. */
        private PdfStream transform(PdfIndirectReference reference, PdfStream stream) {
            PdfDictionary dictionary = stream.dictionary().toBuilder().remove("Length").build();
            PdfStream original = stream.withDictionary(dictionary);
            String type = dictionary.get("Type") instanceof PdfName name ? name.value() : "";
            if (FULLY_RECOMPRESSIBLE_SKIP.contains(type)) {
                return original;
            }
            boolean image = dictionary.get("Subtype") instanceof PdfName subtype && subtype.value().equals("Image");
            PdfStream best = original;
            try {
                if (options.slimFonts() && trueTypeFonts.containsKey(reference) && !hintedFonts.contains(reference)) {
                    PdfStream candidate = slimFont(original, trueTypeFonts.get(reference));
                    if (candidate != null) {
                        PdfStream reflated = reflate(candidate);
                        if (reflated != null && reflated.length() < best.length()) {
                            return reflated;
                        }
                    }
                }
                if (image) {
                    PdfStream candidate = image(reference, original);
                    if (candidate != null && candidate.length() < best.length()) {
                        best = candidate;
                    }
                }
                if (best == original) {
                    PdfStream candidate = reflate(original);
                    if (candidate != null && candidate.length() < best.length()) {
                        best = candidate;
                    }
                }
            } catch (PdfReadLimitExceededException e) {
                throw e;
            } catch (RuntimeException e) {
                return original; // undecodable or damaged: keep the stored bytes
            }
            return best;
        }

        private PdfStream slimFont(PdfStream stream, boolean cid) {
            PdfPartialDecode partial = document.decodePartially(stream);
            if (!partial.complete()) {
                return null;
            }
            byte[] slim = TrueTypeSlimmer.slim(partial.data(), cid);
            if (slim == null || slim.length >= partial.data().length) {
                return null;
            }
            PdfDictionary dictionary = stream.dictionary().toBuilder()
                    .remove("Filter").remove("DecodeParms").remove("DL")
                    .putInt("Length1", slim.length)
                    .build();
            return PdfStream.of(dictionary, slim);
        }

        /** Decodes every filter the reader supports and deflates the result again; null if a filter remains. */
        private PdfStream reflate(PdfStream stream) {
            PdfPartialDecode partial = document.decodePartially(stream);
            if (!partial.complete()) {
                return null;
            }
            PdfDictionary dictionary = stream.dictionary().toBuilder()
                    .remove("Filter").remove("DecodeParms").remove("DL")
                    .putName("Filter", "FlateDecode")
                    .build();
            return PdfStream.of(dictionary, PdfCompressedFileWriter.deflate(partial.data()));
        }

        private PdfStream image(PdfIndirectReference reference, PdfStream stream) {
            PdfDictionary dict = stream.dictionary();
            if (dict.get("ImageMask") instanceof PdfBoolean mask && mask.value()
                    || dict.get("Mask") instanceof PdfArray            // colour-key masking needs exact colours
                    || dict.get("SMaskInData") != null
                    || dict.get("Alternates") != null) {
                return null;
            }
            List<String> filters = filters(dict);
            boolean jpeg = filters.contains("DCTDecode") || filters.contains("DCT");
            if (filters.contains("JPXDecode") || filters.contains("JBIG2Decode") || filters.contains("CCITTFaxDecode")) {
                return null;
            }
            int bpc = (int) number(dict.get("BitsPerComponent"), 8);
            Double dpi = minimumDpi.get(reference);
            boolean scan = scans.contains(reference);
            int targetDpi = scan ? options.scanDpi() : options.imageDpi();
            float quality = scan ? options.scanJpegQuality() : options.jpegQuality();
            boolean downsample = dpi != null && dpi > targetDpi * 1.3;
            if (!downsample && !(jpeg && options.recompressJpegs()) && !(!jpeg && options.convertLosslessPhotos())) {
                return null;
            }
            DecodedImage decoded = decoder.decode(stream, imageResources.get(reference), 0, false);
            if (decoded == null) {
                return null;
            }
            BufferedImage pixels = decoded.image();
            boolean photo = jpeg || bpc >= 8 && photographic(pixels, scan);
            if (!photo && !downsample) {
                return null; // line art stays lossless; reflate() handles it
            }
            boolean resized = false;
            if (downsample) {
                double scale = targetDpi / dpi;
                int w = Math.max(1, (int) Math.ceil(pixels.getWidth() * scale));
                int h = Math.max(1, (int) Math.ceil(pixels.getHeight() * scale));
                if (w < pixels.getWidth() || h < pixels.getHeight()) {
                    pixels = resize(pixels, w, h);
                    resized = true;
                }
            }
            boolean gray = grayscale(pixels);
            PdfDictionary.Builder builder = dict.toBuilder()
                    .remove("Filter").remove("DecodeParms").remove("Decode").remove("DL")
                    .putInt("Width", pixels.getWidth())
                    .putInt("Height", pixels.getHeight())
                    .putInt("BitsPerComponent", 8)
                    .putName("ColorSpace", gray ? "DeviceGray" : "DeviceRGB");
            PdfStream candidate;
            if (photo) {
                builder.putName("Filter", "DCTDecode");
                candidate = PdfStream.of(builder.build(), encodeJpeg(pixels, gray, quality));
            } else {
                builder.putName("Filter", "FlateDecode");
                candidate = PdfStream.of(builder.build(), PdfCompressedFileWriter.deflate(samples(pixels, gray)));
            }
            if (candidate.length() < stream.length()) {
                if (resized) {
                    downsampled++;
                } else {
                    reencoded++;
                }
                return candidate;
            }
            return null;
        }

        private List<String> filters(PdfDictionary dict) {
            PdfObject filter = document.resolve(dict.get("Filter"));
            List<String> names = new ArrayList<>();
            if (filter instanceof PdfName name) {
                names.add(name.value());
            } else if (filter instanceof PdfArray array) {
                for (PdfObject item : array.items()) {
                    if (document.resolve(item) instanceof PdfName name) {
                        names.add(name.value());
                    }
                }
            }
            return names;
        }

        private double number(PdfObject value, double fallback) {
            return document.resolve(value) instanceof PdfNumber number ? number.value().doubleValue() : fallback;
        }
    }

    // -- pixels ------------------------------------------------------------------------------------------------------

    static final int GRAY_PHOTO_LEVELS = 64;

    /** Many distinct colours in a sample grid suggests a photograph rather than line art or text. */
    static boolean photographic(BufferedImage image) {
        return photographic(image, false);
    }

    /**
     * Many distinct colours in a sample grid suggests a photograph rather than line art or text. A scanned page
     * ({@code scan}) that is grey counts with many shades even when the scanner cut its paper to pure white.
     */
    static boolean photographic(BufferedImage image, boolean scan) {
        int w = image.getWidth();
        int h = image.getHeight();
        if ((long) w * h < 4096) {
            return false;
        }
        int stepX = Math.max(1, w / 64);
        int stepY = Math.max(1, h / 64);
        Set<Integer> colours = new HashSet<>();
        int samples = 0;
        int pure = 0;
        boolean gray = true;
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int rgb = image.getRGB(x, y) & 0xFFFFFF;
                colours.add(rgb);
                samples++;
                int r = rgb >> 16;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (Math.abs(r - g) > 2 || Math.abs(g - b) > 2) {
                    gray = false;
                }
                if (rgb == 0xFFFFFF || rgb == 0) {
                    pure++;
                }
            }
        }
        if (gray) {
            // A grey image has at most 256 values, so it never passes the colour test. Many shades on a background
            // that is not exactly white or black is paper or a photograph; drawn grey art keeps its pure background.
            return colours.size() > GRAY_PHOTO_LEVELS && (scan || pure * 2 < samples);
        }
        return colours.size() > Math.max(256, samples / 4);
    }

    static boolean grayscale(BufferedImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = image.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (Math.abs(r - g) > 2 || Math.abs(g - b) > 2) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Progressive bilinear halving, then one final step: close to area averaging, far faster. */
    static BufferedImage resize(BufferedImage source, int width, int height) {
        BufferedImage current = toRgb(source);
        int w = current.getWidth();
        int h = current.getHeight();
        while (w / 2 >= width && h / 2 >= height) {
            w /= 2;
            h /= 2;
            current = scale(current, w, h);
        }
        if (w != width || h != height) {
            current = scale(current, width, height);
        }
        return current;
    }

    private static BufferedImage scale(BufferedImage source, int width, int height) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(source, 0, 0, width, height, null);
        g.dispose();
        return out;
    }

    private static BufferedImage toRgb(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_INT_RGB) {
            return source;
        }
        BufferedImage out = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(source, 0, 0, null);
        g.dispose();
        return out;
    }

    static byte[] encodeJpeg(BufferedImage image, boolean gray, float quality) {
        BufferedImage target;
        if (gray) {
            target = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int value = image.getRGB(x, y) & 0xFF;
                    target.getRaster().setSample(x, y, 0, value);
                }
            }
        } else {
            target = toRgb(image);
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            if (param instanceof JPEGImageWriteParam jpegParam) {
                jpegParam.setOptimizeHuffmanTables(true); // same pixels, a few per cent smaller
            }
            writer.write(null, new IIOImage(target, null, null), param);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
    }

    private static byte[] samples(BufferedImage image, boolean gray) {
        int w = image.getWidth();
        int h = image.getHeight();
        byte[] data = new byte[w * h * (gray ? 1 : 3)];
        int i = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = image.getRGB(x, y);
                if (gray) {
                    data[i++] = (byte) rgb;
                } else {
                    data[i++] = (byte) (rgb >> 16);
                    data[i++] = (byte) (rgb >> 8);
                    data[i++] = (byte) rgb;
                }
            }
        }
        return data;
    }
}
