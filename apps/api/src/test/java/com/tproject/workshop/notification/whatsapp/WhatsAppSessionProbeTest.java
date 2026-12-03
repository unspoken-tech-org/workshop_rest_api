package com.tproject.workshop.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.SessionState;
import com.tproject.workshop.notification.whatsapp.WhatsAppSessionGateway.SessionSnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class WhatsAppSessionProbeTest {

    @Mock private WhatsAppNotificationProperties properties;
    @Mock private WhatsAppSessionGateway gateway;
    @Mock private WhatsAppObservability observability;

    @InjectMocks private WhatsAppSessionProbe probe;

    @Test
    void shouldStaySilent_whenWahaIsDisabled() {
        when(properties.usesWaha()).thenReturn(false);

        probe.probe();

        verifyNoInteractions(gateway, observability);
    }

    @Test
    void shouldMarkSessionUp_whenTheProviderReportsWorking() {
        when(properties.usesWaha()).thenReturn(true);
        when(gateway.snapshot()).thenReturn(SessionSnapshot.working("5511987654321"));

        probe.probe();

        verify(observability).sessionUp(true);
        verify(observability).sessionStateChanged(SessionState.UNKNOWN, SessionState.WORKING);
    }

    @Test
    void shouldMarkSessionDown_whenTheProviderReportsStopped() {
        when(properties.usesWaha()).thenReturn(true);
        when(gateway.snapshot()).thenReturn(SessionSnapshot.stopped());

        probe.probe();

        verify(observability).sessionUp(false);
        verify(observability).sessionStateChanged(SessionState.UNKNOWN, SessionState.STOPPED);
    }

    @Test
    void shouldEmitOnlyOnStateTransitions() {
        when(properties.usesWaha()).thenReturn(true);
        when(gateway.snapshot()).thenReturn(SessionSnapshot.working("5511987654321"));

        probe.probe();
        verify(observability).sessionStateChanged(SessionState.UNKNOWN, SessionState.WORKING);

        reset(observability);
        probe.probe();
        verify(observability).sessionUp(true);
        verify(observability, never()).sessionStateChanged(any(), any());

        when(gateway.snapshot()).thenReturn(SessionSnapshot.stopped());
        probe.probe();
        verify(observability).sessionUp(false);
        verify(observability).sessionStateChanged(SessionState.WORKING, SessionState.STOPPED);
    }

    @Test
    void shouldMapFreeTextStatusesToUnknown_withoutEmittingAFirstEvent() {
        when(properties.usesWaha()).thenReturn(true);
        when(gateway.snapshot()).thenReturn(new SessionSnapshot("FAILED_ENGINE", null));

        probe.probe();

        verify(observability).sessionUp(false);
        verify(observability, never())
                .sessionStateChanged(SessionState.UNKNOWN, SessionState.UNKNOWN);
    }

    @Test
    void shouldMarkSessionDownAndNotThrow_whenTheGatewayBreaksItsContract() {
        when(properties.usesWaha()).thenReturn(true);
        when(gateway.snapshot()).thenThrow(new IllegalStateException("boom"));

        assertThatCode(probe::probe).doesNotThrowAnyException();

        verify(observability).sessionUp(false);
        verify(observability, never()).sessionStateChanged(any(), any());
    }
}
