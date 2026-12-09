package com.tproject.workshop.controller.impl;

import com.tproject.workshop.controller.CatalogController;
import com.tproject.workshop.dto.catalog.CatalogSimilarRequest;
import com.tproject.workshop.dto.catalog.CatalogSimilarResponse;
import com.tproject.workshop.service.CatalogSimilarService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class CatalogControllerImpl implements CatalogController {

    private final CatalogSimilarService catalogSimilarService;

    @Override
    public CatalogSimilarResponse findSimilar(CatalogSimilarRequest request) {
        return catalogSimilarService.findSimilar(request);
    }
}
