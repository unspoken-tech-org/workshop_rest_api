package com.tproject.workshop.photo.cleanup;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;

class PhotoCleanupJobTest {

    @Test
    void shouldNotPropagateFailuresToTheScheduler() {
        PhotoCleanupService service = mock(PhotoCleanupService.class);
        doThrow(new IllegalStateException("db down")).when(service).run();

        assertThatCode(() -> new PhotoCleanupJob(service).cleanup()).doesNotThrowAnyException();
        verify(service).run();
    }
}
