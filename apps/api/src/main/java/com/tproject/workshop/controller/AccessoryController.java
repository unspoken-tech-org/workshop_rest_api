package com.tproject.workshop.controller;

import com.tproject.workshop.config.openapi.ApiGlobalResponses;
import com.tproject.workshop.dto.serviceorder.AccessoriesResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@PreAuthorize("hasAnyRole('ADMIN', 'SERVICE')")
@Tag(name = "Accessories", description = "Accessory catalog of service orders")
@RequestMapping("/v1/accessories")
public interface AccessoryController {

    @Operation(
            summary = "Search accessories",
            description = "Autocomplete plus quick suggestions (most used for the device type).")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Accessories found")
    @GetMapping
    AccessoriesResponse search(
            @Parameter(description = "Text typed by the user")
                    @RequestParam(value = "q", required = false)
                    @Size(max = 120)
                    String q,
            @Parameter(description = "Device type for the suggestions")
                    @RequestParam(value = "typeId", required = false)
                    Integer typeId);
}
