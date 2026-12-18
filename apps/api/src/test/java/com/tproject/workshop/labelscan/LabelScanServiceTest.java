package com.tproject.workshop.labelscan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tproject.workshop.errorhandling.ErrorCode;
import com.tproject.workshop.exception.LabelScanDailyLimitException;
import com.tproject.workshop.exception.LabelScanException;
import com.tproject.workshop.integration.support.TestClock;
import com.tproject.workshop.labelscan.extractor.LabelExtractionUnavailableException;
import com.tproject.workshop.labelscan.extractor.LabelExtractor;
import com.tproject.workshop.repository.CustomerRepository;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc;
import com.tproject.workshop.storage.PhotoStorage;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class LabelScanServiceTest {

    /** 23:00 in São Paulo: one hour to the workshop midnight. */
    private static final Instant NOW = Instant.parse("2026-12-19T02:00:00Z");

    private static final MockMultipartFile JPEG =
            new MockMultipartFile(
                    "image",
                    "l.jpg",
                    "image/jpeg",
                    new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1});

    @Mock private LabelExtractor extractor;
    @Mock private LabelScanMatcher matcher;
    @Mock private LabelScanRepositoryJdbc repository;
    @Mock private CustomerRepository customerRepository;
    @Mock private PhotoStorage photoStorage;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private LabelScanService service;

    @BeforeEach
    void setUp() {
        service =
                new LabelScanService(
                        extractor,
                        matcher,
                        repository,
                        customerRepository,
                        new LabelScanProperties(100, true, null, null),
                        photoStorage,
                        new LabelScanMetrics(meters),
                        new ObjectMapper(),
                        TestClock.fixed(NOW));
    }

    @Test
    void shouldThrow429WithSecondsToSaoPauloMidnight_whenDailyLimitIsReached() {
        when(customerRepository.existsById(5)).thenReturn(true);
        when(repository.countCreatedSince(Instant.parse("2026-12-18T03:00:00Z"))).thenReturn(100L);

        assertThatThrownBy(() -> service.create("5", JPEG))
                .isInstanceOfSatisfying(
                        LabelScanDailyLimitException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(3600));
        verify(extractor, never()).extract(any());
        assertThat(
                        meters.get(LabelScanMetrics.REQUESTS)
                                .tag("operation", "create")
                                .tag("status", "429")
                                .counter()
                                .count())
                .isEqualTo(1.0);
    }

    @Test
    void shouldMapExtractorFailureTo503_withoutPersisting() {
        when(customerRepository.existsById(5)).thenReturn(true);
        when(repository.countCreatedSince(any())).thenReturn(0L);
        when(extractor.extract(any())).thenThrow(new LabelExtractionUnavailableException("down"));

        assertThatThrownBy(() -> service.create("5", JPEG))
                .isInstanceOfSatisfying(
                        LabelScanException.class,
                        e ->
                                assertThat(e.getErrorCode())
                                        .isEqualTo(ErrorCode.LABEL_EXTRACTION_UNAVAILABLE));
        verify(repository, never()).insert(any());
    }

    @Test
    void shouldBuildSampleKeyWithExtension() {
        java.util.UUID id = java.util.UUID.fromString("6f1c2b9e-0d7a-4c1e-9d5e-3b8f2a1c4d5e");

        assertThat(LabelScanService.sampleKey(id, "image/jpeg"))
                .isEqualTo("label-scan-samples/6f1c2b9e-0d7a-4c1e-9d5e-3b8f2a1c4d5e.jpg");
    }
}
