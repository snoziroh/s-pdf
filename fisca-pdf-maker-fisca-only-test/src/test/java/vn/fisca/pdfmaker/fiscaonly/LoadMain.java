package vn.fisca.pdfmaker.fiscaonly;

import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.core.FiscaPdfMaker;

import java.util.HashMap;
import java.util.Map;

/**
 * Child-JVM workload of {@link FiscaLoadTest}: converts the workload round-robin in a small heap and reports the live
 * heap after a full GC a quarter of the way in and at the end ("HEAP early late").
 */
public final class LoadMain {

    private LoadMain() {
    }

    public static void main(String[] args) throws Exception {
        int rounds = Integer.parseInt(args[0]);
        DocumentRenderer renderer = FiscaPdfMaker.builder().systemFonts(false).downloadFonts(false).build();
        Map<String, Integer> pages = new HashMap<>();
        long early = 0;

        for (int round = 0; round < rounds; round++) {
            for (String file : FiscaLoadTest.WORKLOAD) {
                int count = FiscaLoadTest.convert(renderer, file).metadata().pageCount();
                Integer expected = pages.putIfAbsent(file, count);
                if (expected != null && expected != count) {
                    throw new IllegalStateException(file + " changed from " + expected + " to " + count + " pages");
                }
            }
            if (round == rounds / 4) {
                early = liveHeap();
            }
        }

        System.out.println("HEAP " + early + " " + liveHeap());
    }

    private static long liveHeap() {
        for (int i = 0; i < 3; i++) {
            System.gc();
        }
        Runtime runtime = Runtime.getRuntime();

        return runtime.totalMemory() - runtime.freeMemory();
    }
}
