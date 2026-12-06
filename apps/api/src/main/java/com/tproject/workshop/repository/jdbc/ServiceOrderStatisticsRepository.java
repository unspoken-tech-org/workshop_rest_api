package com.tproject.workshop.repository.jdbc;

import com.tproject.workshop.dto.serviceorder.ServiceOrderStatisticsResponse;

public interface ServiceOrderStatisticsRepository {

    ServiceOrderStatisticsResponse getStatistics();
}
