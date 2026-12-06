package com.tproject.workshop.service;

import com.tproject.workshop.dto.serviceorder.ServiceOrderStatisticsResponse;
import com.tproject.workshop.repository.jdbc.ServiceOrderStatisticsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ServiceOrderStatisticsService {

    private final ServiceOrderStatisticsRepository serviceOrderStatisticsRepository;

    public ServiceOrderStatisticsResponse getStatistics() {
        return serviceOrderStatisticsRepository.getStatistics();
    }
}
