package com.tproject.workshop.repository;

import com.tproject.workshop.enums.ContactDeliveryStatus;
import com.tproject.workshop.model.CustomerContact;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CustomerContactRepository extends JpaRepository<CustomerContact, Integer> {

    Optional<CustomerContact> findFirstByDeviceIdOrderByLastContactDescIdDesc(int deviceId);

    /** Latest contact that reached the customer: FAILED automatic attempts do not count. */
    Optional<CustomerContact> findFirstByDeviceIdAndDeliveryStatusNotOrderByLastContactDescIdDesc(
            int deviceId, ContactDeliveryStatus deliveryStatus);
}
