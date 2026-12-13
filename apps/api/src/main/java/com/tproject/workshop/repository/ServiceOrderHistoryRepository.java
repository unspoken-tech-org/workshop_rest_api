package com.tproject.workshop.repository;

import com.tproject.workshop.model.ServiceOrderHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ServiceOrderHistoryRepository extends JpaRepository<ServiceOrderHistory, Integer> {

    @Query(
            """
            SELECT h FROM ServiceOrderHistory h LEFT JOIN FETCH h.technician
            WHERE h.device.id = :orderId AND h.fieldName = :fieldName
            ORDER BY h.historyDate DESC, h.id DESC
            """)
    List<ServiceOrderHistory> findByOrderIdAndFieldNameWithTechnicianOrderByNewest(
            @Param("orderId") Integer orderId, @Param("fieldName") String fieldName);
}
