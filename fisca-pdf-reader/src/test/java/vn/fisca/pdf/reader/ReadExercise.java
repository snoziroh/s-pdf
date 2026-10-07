package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfStream;

/** Touches everything the reader exposes, so hostile input has every chance to misbehave. */
final class ReadExercise {

    private ReadExercise() {
    }

    /** Limits that keep hostile mutations cheap: nothing here may allocate gigabytes. */
    static PdfReadLimits tightLimits() {
        return PdfReadLimits.defaults().toBuilder()
                .maxFileBytes(64L << 20).maxObjects(200_000).maxPages(20_000).maxStreamBytes(16L << 20)
                .maxDecodedStreamBytes(16L << 20).maxArrayEntries(100_000).maxDictionaryEntries(100_000)
                .maxStringBytes(1 << 20).maxXrefSections(100).maxObjectStreamObjects(50_000).build();
    }

    static void everything(byte[] bytes, PdfReadLimits limits) {
        try (PdfReadDocument document = PdfReader.open(bytes, limits)) {
            document.version();
            document.trailer();
            document.catalog().version();
            document.catalog().get("Pages");
            document.revisionCount();
            document.info().creationDate();
            document.info().modDate();
            document.documentId();
            int count = document.pageCount();
            for (int i = 0; i < Math.min(count, 50); i++) {
                PdfPageView page = document.page(i);
                page.mediaBox();
                page.cropBox();
                page.rotation();
                page.resources().entries();
                for (PdfStream stream : page.contentStreams()) {
                    document.decode(stream);
                }
            }
        }
    }
}
