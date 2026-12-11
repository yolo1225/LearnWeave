package com.example.learnweave.platform;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;

class PdfProcessingLimitsTest {
    @Test void frozenLimitsRoundTripAsIntegersAndDoNotConfuseMbWithMib() {
        var limits = PdfProcessingLimits.defaults(50L * 1024 * 1024);
        var json = JsonMapper.builder().build();
        assertThat(json.readValue(json.writeValueAsString(limits), PdfProcessingLimits.class)).isEqualTo(limits);
        assertThat(PdfProcessingLimits.defaults(200L * 1024 * 1024).maxInputBytes()).isEqualTo(200_000_000L);
    }

    @Test void supplierAndPlatformResourceCeilingsCannotBeRaisedBySavedConfiguration() {
        var baseline = PdfProcessingLimits.defaults(50L * 1024 * 1024);
        assertThatThrownBy(() -> new PdfProcessingLimits(200_000_001L, baseline.maxPages(),
                baseline.maxArchiveBytes(), baseline.maxUncompressedBytes(), baseline.maxArchiveEntries(),
                baseline.maxJsonBytes(), baseline.maxBlocks(), baseline.maxTextCodePoints(), baseline.maxImages(),
                baseline.maxImageBytes(), baseline.maxImagePixels(), baseline.maxDerivedBytes(), baseline.maxTableRows(),
                baseline.maxTableColumns(), baseline.maxTableCells(), baseline.supplierTimeoutSeconds()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
