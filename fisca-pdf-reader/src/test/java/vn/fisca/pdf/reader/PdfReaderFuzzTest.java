package vn.fisca.pdf.reader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Deterministic mutation fuzzing. A mutated file may still parse, or fail with a {@link PdfReadException}; anything else
 * (IndexOutOfBounds, NegativeArraySize, StackOverflow, OutOfMemory...) is a bug, and a hang fails the timeout.
 */
class PdfReaderFuzzTest {

    private static final int MUTATIONS_PER_SEED = 1000;

    private static byte[] mutate(byte[] original, Random random) {
        byte[] data = original.clone();
        int edits = 1 + random.nextInt(4);
        for (int e = 0; e < edits; e++) {
            switch (random.nextInt(7)) {
                case 0 -> data[random.nextInt(data.length)] = (byte) random.nextInt(256);
                case 1 -> data[random.nextInt(data.length)] ^= (byte) (1 << random.nextInt(8));
                case 2 -> data = java.util.Arrays.copyOf(data, 1 + random.nextInt(data.length));
                case 3 -> {
                    int at = random.nextInt(data.length);
                    int len = Math.min(random.nextInt(32), data.length - at);
                    byte[] out = new byte[data.length - len];
                    System.arraycopy(data, 0, out, 0, at);
                    System.arraycopy(data, at + len, out, at, data.length - at - len);
                    data = out;
                }
                case 4 -> {
                    int at = random.nextInt(data.length);
                    int len = 1 + random.nextInt(16);
                    byte[] out = new byte[data.length + len];
                    System.arraycopy(data, 0, out, 0, at);
                    for (int i = 0; i < len; i++) {
                        out[at + i] = (byte) random.nextInt(256);
                    }
                    System.arraycopy(data, at, out, at + len, data.length - at);
                    data = out;
                }
                case 5 -> {
                    // overwrite a run with digits: attacks offsets, lengths and counts
                    int at = random.nextInt(data.length);
                    int len = Math.min(1 + random.nextInt(12), data.length - at);
                    for (int i = 0; i < len; i++) {
                        data[at + i] = (byte) ('0' + random.nextInt(10));
                    }
                }
                default -> {
                    // swap a token-ish structural character for another
                    String structural = "<>[]()/%\n 0endobjstream";
                    int at = random.nextInt(data.length);
                    data[at] = (byte) structural.charAt(random.nextInt(structural.length()));
                }
            }
            if (data.length == 0) {
                data = new byte[]{'%'};
            }
        }
        return data;
    }

    private static Map<String, byte[]> seeds() {
        TestPdf info = TestPdf.pages(3).obj(20, "<< /Title (T) /CreationDate (D:20260101000000Z) >>");
        byte[] classic = info.classic("/Root 1 0 R /Info 20 0 R /ID [<00> <01>]");
        return Map.of(
                "classic", classic,
                "xref stream + object streams", TestPdf.pages(3).xrefStream(1, false, 1, 2, 3, 5, 7),
                "xref stream + predictor", TestPdf.pages(3).xrefStream(1, true, 1, 2),
                "hybrid", TestPdf.pages(2).hybrid(1, 50, 51, 1, 2),
                "incremental", TestPdf.incrementalUpdate(classic, Map.of(20, "<< /Title (New) >>"), 1, "/Info 20 0 R"));
    }

    @Test
    @Timeout(180)
    void mutatedPdfsEitherParseOrFailAsReadExceptions() {
        PdfReadLimits limits = ReadExercise.tightLimits();
        int parsed = 0;
        int rejected = 0;
        for (Map.Entry<String, byte[]> seed : seeds().entrySet()) {
            Random random = new Random(0xF15CA + seed.getKey().hashCode());
            ReadExercise.everything(seed.getValue(), limits); // the seed itself is valid
            for (int i = 0; i < MUTATIONS_PER_SEED; i++) {
                byte[] mutated = mutate(seed.getValue(), random);
                try {
                    ReadExercise.everything(mutated, limits);
                    parsed++;
                } catch (PdfReadException expected) {
                    rejected++;
                } catch (Throwable unexpected) {
                    throw new AssertionError("Seed '" + seed.getKey() + "' mutation " + i + " (file of " + mutated.length
                            + " bytes) escaped as " + unexpected, unexpected);
                }
            }
        }
        assertThat(parsed + rejected).isEqualTo(seeds().size() * MUTATIONS_PER_SEED);
        assertThat(rejected).as("mutations that were rejected").isGreaterThan(500);
        System.out.println("[fuzz] parsed=" + parsed + " rejected=" + rejected);
    }

    @Test
    @Timeout(120)
    void truncationAtEveryByteBoundaryNeverEscapes() {
        byte[] classic = TestPdf.pages(2).classic("/Root 1 0 R");
        byte[] modern = TestPdf.pages(2).xrefStream(1, true, 1, 2, 3);
        PdfReadLimits limits = ReadExercise.tightLimits();
        for (byte[] full : new byte[][]{classic, modern}) {
            for (int length = 0; length < full.length; length++) {
                byte[] truncated = java.util.Arrays.copyOf(full, length);
                try {
                    ReadExercise.everything(truncated, limits);
                } catch (PdfReadException expected) {
                    // fine
                } catch (Throwable unexpected) {
                    throw new AssertionError("Truncation to " + length + " bytes escaped as " + unexpected, unexpected);
                }
            }
        }
    }
}
