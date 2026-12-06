package com.tproject.workshop.service;

import com.tproject.workshop.events.ServiceOrderViewedEvent;
import com.tproject.workshop.repository.ServiceOrderRepository;
import java.sql.Timestamp;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
@RequiredArgsConstructor
@Slf4j
public class ServiceOrderViewedEventListener {

    private final ServiceOrderRepository serviceOrderRepository;
    private final Clock clock;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Async
    public void onServiceOrderViewed(ServiceOrderViewedEvent event) {
        try {
            log.debug("Service order {} viewed, updating lastViewedAt", event.getServiceOrderId());
            int updated =
                    serviceOrderRepository.updateLastViewedAt(
                            event.getServiceOrderId(), Timestamp.from(clock.instant()));
            if (updated == 0) {
                log.warn(
                        "Service order {} not found, lastViewedAt not updated",
                        event.getServiceOrderId());
            }
        } catch (Exception ex) {
            // Async listener: log at warn so unhandled non-request ERROR logs do not trigger deploy
            // rollback.
            log.warn(
                    "Failed to update lastViewedAt for service order {}",
                    event.getServiceOrderId(),
                    ex);
        }
    }
}
