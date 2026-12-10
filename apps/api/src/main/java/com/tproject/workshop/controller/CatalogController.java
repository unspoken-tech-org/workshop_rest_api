package com.tproject.workshop.controller;

import com.tproject.workshop.config.openapi.ApiGlobalResponses;
import com.tproject.workshop.dto.catalog.CatalogSimilarRequest;
import com.tproject.workshop.dto.catalog.CatalogSimilarResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

@PreAuthorize("hasAnyRole('ADMIN', 'SERVICE')")
@RequestMapping("/v1/catalogs")
@Tag(name = "Catalog", description = "Checks shared by equipment types, brands and models")
public interface CatalogController {

    @Operation(
            summary = "Find existing or similar catalog names",
            description =
                    "Tells whether a type, brand or model name already exists or has look-alikes. Read-only: nothing is created.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Check completed successfully")
    @PostMapping("/similar")
    CatalogSimilarResponse findSimilar(@RequestBody @Valid CatalogSimilarRequest request);
}
