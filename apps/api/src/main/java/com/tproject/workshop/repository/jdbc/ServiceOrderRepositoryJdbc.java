package com.tproject.workshop.repository.jdbc;

import com.tproject.workshop.dto.serviceorder.AccessoriesResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderQuery;
import com.tproject.workshop.dto.serviceorder.ServiceOrderResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderSearchQuery;
import com.tproject.workshop.dto.serviceorder.ServiceOrderSummaryResponse;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;

public interface ServiceOrderRepositoryJdbc {

    Optional<ServiceOrderResponse> findById(int orderId, Duration undoCloseWindow);

    /**
     * @param search the classified {@code q} ({@link ServiceOrderSearchQuery#NONE} without one)
     * @param alert canonical {@code ServiceOrderAlertEnum} name, or {@code null}
     * @param readyDays threshold of the {@code READY_AWAITING_PICKUP} alert
     * @param noContactDays threshold of the {@code WITHOUT_CONTACT} alert
     */
    Page<ServiceOrderSummaryResponse> list(
            ServiceOrderQuery query,
            ServiceOrderSearchQuery search,
            String orderByField,
            String orderByDirection,
            String alert,
            int readyDays,
            int noContactDays);

    List<AccessoriesResponse.Item> searchAccessories(String queryKey, int limit);

    List<AccessoriesResponse.Item> suggestAccessories(Integer typeId, int limit);

    /** Replaces the accessories of an order, creating unknown names by {@code name_key}. */
    void replaceAccessories(int orderId, List<String> names);
}
