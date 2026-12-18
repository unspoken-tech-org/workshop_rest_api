package com.tproject.workshop.errorhandling;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ErrorCodeLabelScanTest {

    @Test
    void shouldKeepContractLiteralsAndStatusesForLabelScans() {
        assertThat(ErrorCode.LABEL_SCAN_ALREADY_USED.code()).isEqualTo("label-scan.already-used");
        assertThat(ErrorCode.LABEL_SCAN_ALREADY_USED.status().value()).isEqualTo(409);
        assertThat(ErrorCode.LABEL_SCAN_SAMPLE_NOT_ELIGIBLE.code())
                .isEqualTo("label-scan.sample-not-eligible");
        assertThat(ErrorCode.LABEL_SCAN_SAMPLE_NOT_ELIGIBLE.status().value()).isEqualTo(409);
        assertThat(ErrorCode.LABEL_SCAN_UNSUPPORTED_MEDIA.code())
                .isEqualTo("label-scan.unsupported-media");
        assertThat(ErrorCode.LABEL_SCAN_UNSUPPORTED_MEDIA.status().value()).isEqualTo(415);
        assertThat(ErrorCode.LABEL_SCAN_DAILY_LIMIT_REACHED.code())
                .isEqualTo("label-scan.daily-limit-reached");
        assertThat(ErrorCode.LABEL_SCAN_DAILY_LIMIT_REACHED.status().value()).isEqualTo(429);
        assertThat(ErrorCode.LABEL_EXTRACTION_UNAVAILABLE.code())
                .isEqualTo("label-extraction.unavailable");
        assertThat(ErrorCode.LABEL_EXTRACTION_UNAVAILABLE.status().value()).isEqualTo(503);
        assertThat(ErrorCode.PHOTO_STORAGE_UNAVAILABLE.code())
                .isEqualTo("photo-storage.unavailable");
    }
}
