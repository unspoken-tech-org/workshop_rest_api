package com.tproject.workshop.controller;

import com.tproject.workshop.config.openapi.ApiGlobalResponses;
import com.tproject.workshop.dto.PageResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceCreateRequest;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceDetailResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceMergeRequest;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceUpdateRequest;
import com.tproject.workshop.dto.customerdevice.DuplicateCandidateGroupResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;

@PreAuthorize("hasAnyRole('ADMIN', 'SERVICE')")
@RequestMapping("/v1/customer-devices")
@Tag(
        name = "Customer Devices",
        description = "Manage physical customer devices (AP-XXXX), history, and duplicate merges")
public interface CustomerDeviceController {

    @Operation(
            summary = "List duplicate device candidate groups",
            description =
                    "Returns paginated groups of physical devices that may be duplicates of the same customer, excluding overlapping visits, incompatible disposals, and distinct labels or serial numbers.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Duplicate candidate groups retrieved")
    @GetMapping("/duplicate-candidates")
    PageResponse<DuplicateCandidateGroupResponse> findDuplicateCandidates(
            @Parameter(description = "Zero-based page index")
                    @RequestParam(name = "page", defaultValue = "0")
                    int page,
            @Parameter(description = "Page size (1 to 100)")
                    @RequestParam(name = "size", defaultValue = "20")
                    int size);

    @Operation(
            summary = "Get physical device details",
            description =
                    "Returns physical device details (AP-XXXX), warranty status, duplicate candidates, and ordered service order history.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Physical device retrieved successfully")
    @GetMapping("/{id}")
    CustomerDeviceDetailResponse findById(
            @Parameter(description = "Physical device identifier") @PathVariable("id") int id);

    @Operation(
            summary = "Create physical device",
            description = "Registers a standalone physical device for a customer.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "201", description = "Physical device created successfully")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    CustomerDeviceDetailResponse create(@RequestBody @Valid CustomerDeviceCreateRequest request);

    @Operation(
            summary = "Update physical device",
            description =
                    "Updates fixed attributes of a physical device (type/brand/model, colors, serial number, label, physical notes).")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Physical device updated successfully")
    @PatchMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    CustomerDeviceDetailResponse update(
            @Parameter(description = "Physical device identifier") @PathVariable("id") int id,
            @RequestBody @Valid CustomerDeviceUpdateRequest request);

    @Operation(
            summary = "Merge duplicate physical devices",
            description =
                    "Merges one or more duplicate physical devices of the same customer into the target device, moving all service orders and recording history.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Physical devices merged successfully")
    @PostMapping(path = "/{id}/merge", consumes = MediaType.APPLICATION_JSON_VALUE)
    CustomerDeviceDetailResponse merge(
            @Parameter(description = "Target physical device identifier") @PathVariable("id")
                    int id,
            @RequestBody @Valid CustomerDeviceMergeRequest request);
}
