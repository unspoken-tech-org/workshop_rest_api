package com.tproject.workshop.repository.jdbc;

import com.tproject.workshop.dto.serviceorder.AccessoriesResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderQuery;
import com.tproject.workshop.dto.serviceorder.ServiceOrderResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderSummaryResponse;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;

public interface ServiceOrderRepositoryJdbc {

    Optional<ServiceOrderResponse> findById(int orderId, Duration undoCloseWindow);

    /**
     * @param orderId exact order id parsed from {@code OS-XXXX}/{@code XXXX}, or null
     * @param customerDeviceId exact device id parsed from {@code AP-XXXX}, or null
     * @param searchQuery fuzzy text, or null
     */
    Page<ServiceOrderSummaryResponse> list(
            ServiceOrderQuery query,
            Integer orderId,
            Integer customerDeviceId,
            String searchQuery,
            String orderByField,
            String orderByDirection);

    List<AccessoriesResponse.Item> searchAccessories(String queryKey, int limit);

    List<AccessoriesResponse.Item> suggestAccessories(Integer typeId, int limit);

    /** Replaces the accessories of an order, creating unknown names by {@code name_key}. */
    void replaceAccessories(int orderId, List<String> names);
}
