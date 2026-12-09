package com.tproject.workshop.repository.jdbc;

import com.tproject.workshop.dto.model.ModelSearchParam;
import com.tproject.workshop.dto.model.ModelSearchResponse;
import org.springframework.data.domain.Page;

public interface ModelRepositoryJdbc {
    Page<ModelSearchResponse> searchModels(ModelSearchParam params);
}
