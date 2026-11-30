package com.tproject.workshop.repository;

import com.tproject.workshop.model.CustomerDevice;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CustomerDeviceRepository extends JpaRepository<CustomerDevice, Integer> {
    List<CustomerDevice> findByIdIn(List<Integer> ids);
}
