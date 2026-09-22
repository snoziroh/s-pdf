package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The D21 measuring tool on a committed template: in-process costs are
 * positive, and the child JVM tells a heap that fits from one that runs out
 * of memory.
 */
class RenderResourceProfileTest {

    private static final Path TEMPLATE = Path.of("..", "fixtures", "corpus", "docx", "DOCX-TPL-001", "input.docx");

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
}
