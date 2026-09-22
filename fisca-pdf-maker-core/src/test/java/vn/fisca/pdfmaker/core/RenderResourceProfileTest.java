package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The D21/D23 measuring tool on committed templates: in-process costs are
 * positive, the child JVM tells a heap that fits from one that runs out of
 * memory, and many rounds on one shared renderer leave the heap retained
 * after GC where it was.
 */
class RenderResourceProfileTest {

    private static final Path TEMPLATE = Path.of("..", "fixtures", "corpus", "docx", "DOCX-TPL-001", "input.docx");
    private static final Path WORKBOOK = Path.of("..", "fixtures", "corpus", "xlsx", "XLSX-TPL-001", "input.xlsx");

    @Test
    void measuresTimeCpuAndAllocationOfOneRender() throws Exception {
        RenderResourceProfile.Cost cost = RenderResourceProfile.measure(
                RenderResourceProfile.productionRenderer(), "input.docx", Files.readAllBytes(TEMPLATE), 1, 3);

        assertThat(cost.pages()).isPositive();
        assertThat(cost.outputBytes()).isPositive();
        assertThat(cost.wallMs()).isPositive();
        assertThat(cost.cpuMs()).isPositive();
        assertThat(cost.allocatedMb()).isPositive();
    }

    @Test
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void childJvmSeparatesEnoughHeapFromOutOfMemory() throws Exception {
        RenderResourceProfile.Child enough = RenderResourceProfile.fits(512, List.of(TEMPLATE), 2, 2);

        assertThat(enough.fits()).isTrue();
        assertThat(enough.renders()).isEqualTo(2);
        assertThat(RenderResourceProfile.fits(8, List.of(TEMPLATE), 1, 1).fits()).isFalse();
    }

    @Test
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void sharedRendererRetainsNoHeapAcrossManyRounds() throws Exception {
        RenderResourceProfile.Soak soak = RenderResourceProfile.soak(128, List.of(TEMPLATE, WORKBOOK), 2, 60);

        assertThat(soak.renders().renders()).isEqualTo(120);
        assertThat(soak.retainedMb()).hasSize(60);
        assertThat(soak.growthMb(10)).as("retained heap growth, MB").isLessThan(2);
    }
}
