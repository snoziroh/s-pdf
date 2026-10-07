package vn.fisca.pdfmaker.pdfboxconsumer;

import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.core.FiscaPdfMaker;

import java.nio.file.Files;
import java.nio.file.Path;

/** Converts one file with the default backend; run in a child JVM so the test can see which classes get loaded. */
public final class DefaultBackendMain {

    private DefaultBackendMain() {
    }

    public static void main(String[] args) throws Exception {
        Path input = Path.of(args[0]);
        var renderer = FiscaPdfMaker.builder().systemFonts(false).downloadFonts(false).build();
        var result = renderer.render(RenderRequest.builder(
                InputDocument.of(Files.readAllBytes(input), input.getFileName().toString())).build());

        System.out.println("PAGES=" + result.metadata().pageCount());
    }
}
