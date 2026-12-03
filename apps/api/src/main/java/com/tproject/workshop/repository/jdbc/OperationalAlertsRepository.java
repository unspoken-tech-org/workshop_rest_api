package com.tproject.workshop.repository.jdbc;

import com.tproject.workshop.dto.serviceorder.OperationalAlertsResponse;

public interface OperationalAlertsRepository {

    /**
     * Computes the operational alerts and the repair cycle with the given thresholds. The service
     * layer reads the thresholds from {@code workshop.service-order.alerts}.
     */
    OperationalAlertsResponse getOperationalAlerts(
            int readyDays, int noContactDays, int discardNoticeDays);
}
