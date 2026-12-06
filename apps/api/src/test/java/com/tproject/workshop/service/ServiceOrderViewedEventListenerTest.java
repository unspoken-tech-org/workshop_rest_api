package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.tproject.workshop.events.ServiceOrderViewedEvent;
import com.tproject.workshop.integration.support.TestClock;
import com.tproject.workshop.repository.ServiceOrderRepository;
import java.sql.Timestamp;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ServiceOrderViewedEventListenerTest {

    @Mock private ServiceOrderRepository serviceOrderRepository;
    @Spy private Clock clock = TestClock.FIXED;

    @InjectMocks private ServiceOrderViewedEventListener serviceOrderViewedEventListener;

    @Test
    void shouldUpdateLastViewedAtWhenDeviceExists() {
        when(serviceOrderRepository.updateLastViewedAt(eq(1), any(Timestamp.class))).thenReturn(1);

        serviceOrderViewedEventListener.onServiceOrderViewed(new ServiceOrderViewedEvent(this, 1));

        verify(serviceOrderRepository).updateLastViewedAt(eq(1), any(Timestamp.class));
        verify(serviceOrderRepository, never()).save(any());
    }

    @Test
    void shouldNotThrowWhenDeviceDoesNotExist() {
        when(serviceOrderRepository.updateLastViewedAt(eq(999), any(Timestamp.class)))
                .thenReturn(0);

        assertThatCode(() ->
                        serviceOrderViewedEventListener.onServiceOrderViewed(
                                new ServiceOrderViewedEvent(this, 999)))
                .doesNotThrowAnyException();

        verify(serviceOrderRepository).updateLastViewedAt(eq(999), any(Timestamp.class));
        verify(serviceOrderRepository, never()).save(any());
    }

    @Test
    void shouldSwallowExceptionAndNotPropagateOutOfAsyncListener() {
        when(serviceOrderRepository.updateLastViewedAt(eq(1), any(Timestamp.class)))
                .thenThrow(new RuntimeException("db connection lost"));

        assertThatCode(() ->
                        serviceOrderViewedEventListener.onServiceOrderViewed(
                                new ServiceOrderViewedEvent(this, 1)))
                .doesNotThrowAnyException();
    }
}
