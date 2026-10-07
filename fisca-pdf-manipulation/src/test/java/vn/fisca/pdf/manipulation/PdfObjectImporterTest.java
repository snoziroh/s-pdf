package vn.fisca.pdf.manipulation;

import org.junit.jupiter.api.Test;
import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;
import vn.fisca.pdf.reader.UnsupportedPdfFeatureException;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfObjectImporterTest {

    private static PdfManipulationOptions options(PdfImportPolicy policy) {
        return new PdfManipulationOptions(policy, PdfManipulationLimits.defaults());
    }

    private static byte[] extractAll(byte[] source) {
        try (PdfReadDocument document = PdfReader.open(source)) {
            return Pdfs.run(o -> PdfManipulation.merge(List.of(document), o));
        }
    }

    @Test
    void objectsWithTheSameNumberInDifferentFilesDoNotCollide() {
        byte[] a = Pdfs.pages(3, 1);
        byte[] b = TestPdf.create()
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R] /Count 1 /MediaBox [0 0 50 50] >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>")
                .stream(4, "", TestPdf.latin1("from B"))
                .obj(5, "<< /Type /Font /Subtype /Type1 /BaseFont /Courier >>")
                .classic("/Root 1 0 R");
        try (PdfReadDocument first = PdfReader.open(a); PdfReadDocument second = PdfReader.open(b)) {
            byte[] out = Pdfs.run(o -> PdfManipulation.merge(List.of(first, second), o));
            assertThat(Pdfs.contents(out)).containsExactly("0 0 m 1 10 l S", "0 0 m 1 11 l S", "0 0 m 1 12 l S", "from B");
            try (PdfReadDocument result = PdfReader.open(out)) {
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Catalog"))).isEqualTo(1);
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Font"))).isEqualTo(1);
            }
        }
    }

    @Test
    void inheritedAttributesAreMaterializedAndTheOldParentIsGone() {
        byte[] source = TestPdf.pages(3).classic("/Root 1 0 R"); // /MediaBox and /Rotate live on the /Pages node
        try (PdfReadDocument document = PdfReader.open(source)) {
            byte[] out = Pdfs.run(o -> PdfManipulation.extract(document, List.of(1), o));
            try (PdfReadDocument result = PdfReader.open(out)) {
                PdfDictionary page = result.page(0).dictionary();
                assertThat(page.get("MediaBox")).isNotNull();
                assertThat(page.get("Rotate")).isNotNull();
                assertThat(result.page(0).rotation()).isEqualTo(90);
                assertThat(result.page(0).mediaBox().width()).isEqualTo(200);
                assertThat(page.get("Parent")).isEqualTo(result.catalog().dictionary().get("Pages"));
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Pages"))).isEqualTo(1);
            }
        }
    }

    @Test
    void anInheritedSharedResourceDictionaryStaysSharedAndItsFontsAreCopiedOnce() {
        byte[] source = TestPdf.create()
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 /MediaBox [0 0 100 100] /Resources 6 0 R >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R /Contents 5 0 R >>")
                .obj(4, "<< /Type /Page /Parent 2 0 R /Contents 5 0 R >>")
                .stream(5, "", TestPdf.latin1("BT /F1 12 Tf (x) Tj ET"))
                .obj(6, "<< /Font << /F1 7 0 R >> >>")
                .obj(7, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
                .classic("/Root 1 0 R");
        try (PdfReadDocument result = PdfReader.open(extractAll(source))) {
            assertThat(result.page(0).dictionary().get("Resources")).isInstanceOf(PdfIndirectReference.class);
            assertThat(result.page(0).dictionary().get("Resources")).isEqualTo(result.page(1).dictionary().get("Resources"));
            assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Font"))).isEqualTo(1);
            assertThat(result.page(1).contentStreams()).hasSize(1);
        }
    }

    @Test
    void referenceCyclesTerminate() {
        byte[] source = Pdfs.onePage("/Resources 5 0 R /Annots [7 0 R]")
                .obj(5, "<< /Font << /F1 6 0 R >> /Self 5 0 R >>")
                .obj(6, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Back 5 0 R /Me 6 0 R >>")
                .obj(7, "<< /Type /Annot /Subtype /Text /Rect [0 0 5 5] /Popup 8 0 R /P 3 0 R >>")
                .obj(8, "<< /Type /Annot /Subtype /Popup /Rect [0 0 5 5] /Parent 7 0 R >>")
                .classic("/Root 1 0 R");
        try (PdfReadDocument result = PdfReader.open(extractAll(source))) {
            assertThat(result.pageCount()).isEqualTo(1);
            assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Font"))).isEqualTo(1);
            assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Annot"))).isEqualTo(2);
            assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Pages"))).isEqualTo(1);
            PdfArray annots = (PdfArray) result.resolve(result.page(0).dictionary().get("Annots"));
            PdfDictionary text = (PdfDictionary) result.resolve(annots.items().get(0));
            assertThat(text.get("P")).as("annotation /P points at the output page").isEqualTo(result.page(0).reference());
        }
    }

    @Test
    void streamsAreCopiedRawWhateverTheirFilter() {
        byte[] jpeg = new byte[3000];
        new Random(5).nextBytes(jpeg);
        byte[] odd = new byte[500];
        new Random(6).nextBytes(odd);
        byte[] source = Pdfs.onePage("/Resources << /XObject << /Im0 5 0 R /Im1 6 0 R /Im2 7 0 R >> >>")
                .stream(5, "/Type /XObject /Subtype /Image /Width 8 /Height 8 /ColorSpace /DeviceRGB /BitsPerComponent 8 "
                        + "/Filter /DCTDecode", jpeg)
                .stream(6, "/Type /XObject /Subtype /Image /Width 8 /Height 8 /ColorSpace /DeviceGray /BitsPerComponent 8 "
                        + "/Filter [/ASCII85Decode /LZWDecode /SomeFutureFilter] /DecodeParms [null null << /K 3 >>]", odd)
                .stream(7, "/Type /XObject /Subtype /Image /Width 8 /Height 8 /Filter /JPXDecode", jpeg)
                .classic("/Root 1 0 R");
        try (PdfReadDocument result = PdfReader.open(extractAll(source))) {
            PdfDictionary images = (PdfDictionary) result.resolve(
                    ((PdfDictionary) result.resolve(result.page(0).dictionary().get("Resources"))).get("XObject"));
            PdfStream dct = (PdfStream) result.resolve(images.get("Im0"));
            PdfStream chain = (PdfStream) result.resolve(images.get("Im1"));
            PdfStream jpx = (PdfStream) result.resolve(images.get("Im2"));
            assertThat(dct.data()).isEqualTo(jpeg);
            assertThat(chain.data()).isEqualTo(odd);
            assertThat(jpx.data()).isEqualTo(jpeg);
            assertThat(dct.dictionary().get("Filter")).isEqualTo(PdfName.of("DCTDecode"));
            assertThat(chain.dictionary().get("Filter")).isInstanceOf(PdfArray.class);
            assertThat(chain.dictionary().get("DecodeParms")).isInstanceOf(PdfArray.class);
            assertThat(dct.dictionary().get("Length")).as("a fresh /Length is written for the stored bytes").isNotNull();
            assertThat(((vn.fisca.pdf.core.PdfNumber) dct.dictionary().get("Length")).value().intValue()).isEqualTo(3000);
        }
    }

    @Test
    void anIndirectLengthIsRecomputedNotCopiedStale() {
        byte[] source = TestPdf.create()
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R] /Count 1 /MediaBox [0 0 10 10] >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R /Contents 4 0 R >>")
                .stream(4, "", TestPdf.latin1("0 0 m 5 5 l S"))
                .classic("/Root 1 0 R");
        // object 4's /Length is literal here; rewriting through the reader's stored form must still give the true length
        try (PdfReadDocument result = PdfReader.open(extractAll(source))) {
            PdfStream content = result.page(0).contentStreams().get(0);
            assertThat(((vn.fisca.pdf.core.PdfNumber) content.dictionary().get("Length")).value().intValue())
                    .isEqualTo(content.length());
        }
    }

    @Test
    void sharedResourcesAreNotDuplicatedAcrossManyPages() {
        TestPdf pdf = TestPdf.create();
        StringBuilder kids = new StringBuilder();
        byte[] image = new byte[2000];
        new Random(1).nextBytes(image);
        pdf.obj(1, "<< /Type /Catalog /Pages 2 0 R >>");
        pdf.obj(5, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>");
        pdf.stream(6, "/Type /XObject /Subtype /Image /Width 4 /Height 4 /ColorSpace /DeviceGray /BitsPerComponent 8 "
                + "/Filter /DCTDecode", image);
        pdf.obj(7, "<< /Type /ExtGState /ca 0.5 >>");
        for (int i = 0; i < 100; i++) {
            int page = 10 + 2 * i;
            kids.append(page).append(" 0 R ");
            pdf.obj(page, "<< /Type /Page /Parent 2 0 R /Contents " + (page + 1) + " 0 R /Resources << /Font << /F1 5 0 R >> "
                    + "/XObject << /Im 6 0 R >> /ExtGState << /G 7 0 R >> >> >>");
            pdf.stream(page + 1, "", TestPdf.latin1("BT /F1 10 Tf (page " + i + ") Tj ET /Im Do"));
        }
        pdf.obj(2, "<< /Type /Pages /Kids [" + kids + "] /Count 100 /MediaBox [0 0 100 100] >>");
        try (PdfReadDocument result = PdfReader.open(extractAll(pdf.classic("/Root 1 0 R")))) {
            assertThat(result.pageCount()).isEqualTo(100);
            assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Font"))).isEqualTo(1);
            assertThat(Pdfs.count(result, o -> Pdfs.hasSubtype(o, "Image"))).isEqualTo(1);
            assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "ExtGState"))).isEqualTo(1);
            // 100 pages + 100 contents + 1 font + 1 image + 1 gstate + catalog + tree + info
            assertThat(Pdfs.count(result, o -> o != PdfNull.INSTANCE)).isEqualTo(206);
        }
    }

    @Test
    void outlinesNamesAndStructureAreNotImportedAndLeaveNoDanglingReferences() {
        byte[] source = Pdfs.onePage("/StructParents 0")
                .obj(1, "<< /Type /Catalog /Pages 2 0 R /Outlines 10 0 R /Names 11 0 R /StructTreeRoot 12 0 R /Dests 11 0 R >>")
                .obj(10, "<< /Type /Outlines /First 13 0 R /Last 13 0 R /Count 1 >>")
                .obj(13, "<< /Title (Chapter) /Parent 10 0 R /Dest [3 0 R /Fit] >>")
                .obj(11, "<< /Dests << /Names [(a) [3 0 R /Fit]] >> >>")
                .obj(12, "<< /Type /StructTreeRoot /K [14 0 R] >>")
                .obj(14, "<< /Type /StructElem /S /P /P 12 0 R /Pg 3 0 R >>")
                .classic("/Root 1 0 R");
        try (PdfReadDocument result = PdfReader.open(extractAll(source))) {
            assertThat(result.catalog().dictionary().entries().keySet()).extracting(PdfName::value)
                    .containsExactlyInAnyOrder("Type", "Pages");
            assertThat(result.page(0).dictionary().get("StructParents")).isNull();
            assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "StructElem"))).isZero();
            assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Outlines"))).isZero();
        }
    }

    @Test
    void uriLinksSurviveAndInternalLinksFollowTheirTargetPage() {
        byte[] source = TestPdf.create()
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R 5 0 R] /Count 2 /MediaBox [0 0 100 100] >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R /Contents 4 0 R /Annots [7 0 R 8 0 R 9 0 R 10 0 R] >>")
                .stream(4, "", TestPdf.latin1("0 0 m 1 1 l S"))
                .obj(5, "<< /Type /Page /Parent 2 0 R /Contents 6 0 R >>")
                .stream(6, "", TestPdf.latin1("0 0 m 2 2 l S"))
                .obj(7, "<< /Type /Annot /Subtype /Link /Rect [0 0 9 9] /A << /S /URI /URI (https://example.com) >> >>")
                .obj(8, "<< /Type /Annot /Subtype /Link /Rect [0 0 9 9] /Dest [5 0 R /XYZ 0 0 0] >>")
                .obj(9, "<< /Type /Annot /Subtype /Link /Rect [0 0 9 9] /A << /S /GoTo /D [5 0 R /Fit] >> >>")
                .obj(10, "<< /Type /Annot /Subtype /Link /Rect [0 0 9 9] /Dest (chapter-1) >>")
                .classic("/Root 1 0 R");
        try (PdfReadDocument document = PdfReader.open(source)) {
            // both pages in the output: links to page 2 are remapped to the copy of page 2
            ByteArrayOutputStream both = new ByteArrayOutputStream();
            PdfManipulationReport report = PdfManipulation.extract(document, List.of(0, 1), both);
            assertThat(report.warnings()).anyMatch(w -> w.contains("named destination"));
            try (PdfReadDocument result = PdfReader.open(both.toByteArray())) {
                List<PdfDictionary> annots = annotations(result, 0);
                assertThat(annots.get(0).get("A")).isNotNull();
                PdfArray dest = (PdfArray) annots.get(1).get("Dest");
                assertThat(dest.items().get(0)).isEqualTo(result.page(1).reference());
                PdfDictionary goTo = (PdfDictionary) result.resolve(annots.get(2).get("A"));
                assertThat(((PdfArray) goTo.get("D")).items().get(0)).isEqualTo(result.page(1).reference());
                assertThat(annots.get(3).get("Dest")).isNull();
            }
            // page 2 left out: those destinations are cleared, never left pointing at a missing page
            ByteArrayOutputStream onlyFirst = new ByteArrayOutputStream();
            PdfManipulation.extract(document, List.of(0), onlyFirst);
            try (PdfReadDocument result = PdfReader.open(onlyFirst.toByteArray())) {
                List<PdfDictionary> annots = annotations(result, 0);
                assertThat(annots.get(0).get("A")).isNotNull();
                assertThat(isNull(result.resolve(annots.get(1).get("Dest")))).isTrue();
                PdfDictionary goTo = (PdfDictionary) result.resolve(annots.get(2).get("A"));
                assertThat(isNull(result.resolve(goTo.get("D")))).isTrue();
                assertThat(result.pageCount()).isEqualTo(1);
            }
        }
    }

    private static boolean isNull(PdfObject object) {
        return object == null || object == PdfNull.INSTANCE;
    }

    private static List<PdfDictionary> annotations(PdfReadDocument document, int page) {
        PdfArray array = (PdfArray) document.resolve(document.page(page).dictionary().get("Annots"));
        return array.items().stream().map(item -> (PdfDictionary) document.resolve(item)).toList();
    }

    @Test
    void formWidgetsAreRejectedByDefaultAndDroppedOnRequest() {
        byte[] source = Pdfs.onePage("/Annots [5 0 R 6 0 R]")
                .obj(5, "<< /Type /Annot /Subtype /Widget /FT /Tx /T (name) /Rect [0 0 50 20] >>")
                .obj(6, "<< /Type /Annot /Subtype /Link /Rect [0 0 5 5] /A << /S /URI /URI (u) >> >>")
                .classic("/Root 1 0 R");
        try (PdfReadDocument document = PdfReader.open(source)) {
            assertThatThrownBy(() -> PdfManipulation.extract(document, List.of(0), new ByteArrayOutputStream()))
                    .isInstanceOf(UnsupportedPdfFeatureException.class).hasMessageContaining("widgets");
            PdfImportPolicy drop = new PdfImportPolicy(PdfImportPolicy.FormPolicy.DROP_WIDGETS,
                    PdfImportPolicy.OptionalContentPolicy.REJECT);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PdfManipulationReport report = PdfManipulation.extract(document, List.of(0), out, options(drop));
            assertThat(report.warnings()).anyMatch(w -> w.contains("widgets"));
            try (PdfReadDocument result = PdfReader.open(out.toByteArray())) {
                assertThat(annotations(result, 0)).hasSize(1);
                assertThat(Pdfs.count(result, o -> Pdfs.hasSubtype(o, "Widget"))).isZero();
            }
        }
    }

    @Test
    void optionalContentIsRejectedByDefaultAndKeptVisibleOnRequest() {
        byte[] source = Pdfs.onePage("/Resources << /Properties << /MC0 5 0 R >> >>")
                .obj(5, "<< /Type /OCG /Name (Layer) >>").classic("/Root 1 0 R");
        try (PdfReadDocument document = PdfReader.open(source)) {
            assertThatThrownBy(() -> PdfManipulation.extract(document, List.of(0), new ByteArrayOutputStream()))
                    .isInstanceOf(UnsupportedPdfFeatureException.class).hasMessageContaining("optional content");
            PdfImportPolicy keep = new PdfImportPolicy(PdfImportPolicy.FormPolicy.REJECT,
                    PdfImportPolicy.OptionalContentPolicy.KEEP_VISIBLE);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PdfManipulationReport report = PdfManipulation.extract(document, List.of(0), out, options(keep));
            assertThat(report.warnings()).anyMatch(w -> w.contains("Optional content"));
            try (PdfReadDocument result = PdfReader.open(out.toByteArray())) {
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "OCG"))).isEqualTo(1);
            }
        }
    }

    @Test
    void theSourceMayBeClosedAfterImportingAndBeforeWriting() {
        PdfReadDocument source = PdfReader.open(Pdfs.pages(3, 7));
        PdfOutputDocument output = new PdfOutputDocument();
        output.importPage(source, 2);
        output.importPage(source, 0);
        source.close();
        byte[] bytes = Pdfs.run(output::write);
        assertThat(Pdfs.contents(bytes)).containsExactly("0 0 m 7 12 l S", "0 0 m 7 10 l S");
        assertThatThrownBy(() -> output.importPage(source, 1)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void importedStreamBytesBelongToTheDestination() {
        byte[] data = new byte[100];
        Arrays.fill(data, (byte) 'x');
        byte[] source = Pdfs.onePage("/Resources << /XObject << /F 5 0 R >> >>")
                .stream(5, "/Subtype /Form /BBox [0 0 1 1]", data).classic("/Root 1 0 R");
        PdfReadDocument document = PdfReader.open(source);
        PdfOutputDocument output = new PdfOutputDocument();
        output.importPage(document, 0);
        document.close();
        try (PdfReadDocument result = PdfReader.open(Pdfs.run(output::write))) {
            assertThat(Pdfs.count(result, o -> o instanceof PdfStream s && Arrays.equals(s.data(), data))).isEqualTo(1);
        }
    }

    // ---- hostile graphs and limits ---------------------------------------------------------------------------------

    private static byte[] chain(int links) {
        TestPdf pdf = Pdfs.onePage("/Resources 10 0 R");
        for (int i = 0; i < links; i++) {
            pdf.obj(10 + i, i == links - 1 ? "<< /End true >>" : "<< /Next " + (11 + i) + " 0 R >>");
        }
        return pdf.classic("/Root 1 0 R");
    }

    @Test
    void aChainRightAtTheDepthLimitImportsAndOneLinkLongerIsRefused() {
        PdfManipulationOptions limited = new PdfManipulationOptions(PdfImportPolicy.defaults(),
                new PdfManipulationLimits(1_000_000, 1L << 30, 1_000, 50));
        // the page reaches the first object at depth 0, so a chain of limit + 1 objects is the longest allowed
        try (PdfReadDocument ok = PdfReader.open(chain(51)); PdfReadDocument tooDeep = PdfReader.open(chain(52))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PdfManipulation.extract(ok, List.of(0), out, limited);
            assertThat(Pdfs.count(PdfReader.open(out.toByteArray()), o -> o instanceof PdfDictionary d && d.get("Next") != null))
                    .isEqualTo(50);
            assertThatThrownBy(() -> PdfManipulation.extract(tooDeep, List.of(0), new ByteArrayOutputStream(), limited))
                    .isInstanceOf(PdfImportLimitExceededException.class).hasMessageContaining("deeper");
        }
    }

    @Test
    void aVeryLongChainDoesNotOverflowTheStack() {
        PdfManipulationOptions deep = new PdfManipulationOptions(PdfImportPolicy.defaults(),
                new PdfManipulationLimits(1_000_000, 1L << 30, 1_000, 100_000));
        try (PdfReadDocument document = PdfReader.open(chain(20_000))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PdfManipulation.extract(document, List.of(0), out, deep);
            assertThat(PdfReader.open(out.toByteArray()).pageCount()).isEqualTo(1);
        }
    }

    @Test
    void selfReferencesAndResourceCyclesAreLegalAndFinish() {
        byte[] source = Pdfs.onePage("/Resources 5 0 R /Group 6 0 R /Annots [7 0 R]")
                .obj(5, "<< /XObject << /Me 8 0 R >> /Pattern << /P 5 0 R >> >>")
                .obj(6, "<< /S /Transparency /Self 6 0 R >>")
                .obj(7, "<< /Type /Annot /Subtype /Text /Rect [0 0 1 1] /Popup 7 0 R >>")
                .stream(8, "/Subtype /Form /BBox [0 0 1 1] /Resources 5 0 R", TestPdf.latin1("q Q"))
                .classic("/Root 1 0 R");
        try (PdfReadDocument result = PdfReader.open(extractAll(source))) {
            assertThat(result.pageCount()).isEqualTo(1);
            assertThat(Pdfs.count(result, o -> Pdfs.hasSubtype(o, "Form"))).isEqualTo(1);
        }
    }

    @Test
    void aHugeArrayOfSharedReferencesImportsEachObjectOnce() {
        StringBuilder array = new StringBuilder("[");
        for (int i = 0; i < 5000; i++) {
            array.append("6 0 R ");
        }
        byte[] source = Pdfs.onePage("/Resources << /ProcSet " + array + "] >>")
                .obj(6, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>").classic("/Root 1 0 R");
        try (PdfReadDocument result = PdfReader.open(extractAll(source))) {
            assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Font"))).isEqualTo(1);
        }
    }

    @Test
    void objectStreamAndPageCountLimitsAreEnforced() {
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(10, 3))) {
            PdfManipulationOptions fewObjects = new PdfManipulationOptions(PdfImportPolicy.defaults(),
                    new PdfManipulationLimits(5, 1L << 30, 1_000, 100));
            assertThatThrownBy(() -> PdfManipulation.merge(List.of(document), new ByteArrayOutputStream(), fewObjects))
                    .isInstanceOf(PdfImportLimitExceededException.class).hasMessageContaining("objects");
            PdfManipulationOptions fewPages = new PdfManipulationOptions(PdfImportPolicy.defaults(),
                    new PdfManipulationLimits(1_000, 1L << 30, 4, 100));
            assertThatThrownBy(() -> PdfManipulation.merge(List.of(document), new ByteArrayOutputStream(), fewPages))
                    .isInstanceOf(PdfImportLimitExceededException.class).hasMessageContaining("pages");
            PdfManipulationOptions fewBytes = new PdfManipulationOptions(PdfImportPolicy.defaults(),
                    new PdfManipulationLimits(1_000, 20, 1_000, 100));
            assertThatThrownBy(() -> PdfManipulation.merge(List.of(document), new ByteArrayOutputStream(), fewBytes))
                    .isInstanceOf(PdfImportLimitExceededException.class).hasMessageContaining("stream bytes");
        }
    }

    @Test
    void importObjectCopiesAStandaloneGraph() {
        byte[] source = Pdfs.onePage("/Resources << /Font << /F1 5 0 R >> >>")
                .obj(5, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Next 6 0 R >>")
                .obj(6, "<< /Back 5 0 R >>").classic("/Root 1 0 R");
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = new PdfOutputDocument();
            PdfIndirectReference font = output.importer().importObject(document, new PdfIndirectReference(5));
            PdfIndirectReference again = output.importer().importObject(document, new PdfIndirectReference(5));
            assertThat(again).isEqualTo(font);
        }
    }
}
