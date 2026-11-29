package com.tproject.workshop.controller;

import com.tproject.workshop.config.openapi.ApiGlobalResponses;
import com.tproject.workshop.dto.PageResponse;
import com.tproject.workshop.dto.deviceStatistics.DeviceStatisticsOutputDtoRecord;
import com.tproject.workshop.dto.serviceorder.ServiceOrderCreateRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderDepartureDateRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderQuery;
import com.tproject.workshop.dto.serviceorder.ServiceOrderResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderRevisionRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderStatusRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderSummaryResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderUpdateRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderUrgencyRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

@PreAuthorize("hasAnyRole('ADMIN', 'SERVICE')")
@Tag(name = "Service Orders", description = "Service orders (one visit of a physical device)")
@RequestMapping("/v1/service-orders")
public interface ServiceOrderController {

    @Operation(
            summary = "Open service order",
            description =
                    "Opens an order for an existing physical device (customerDeviceId) or a new one"
                            + " (newDevice) in one transaction. Honours Idempotency-Key. A revision"
                            + " outside the warranty is accepted with warnings.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "201", description = "Service order opened")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ServiceOrderResponse open(@RequestBody @Valid ServiceOrderCreateRequest request);

    @Operation(summary = "List service orders", description = "Paginated and filtered list.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Service orders listed")
    @GetMapping
    PageResponse<ServiceOrderSummaryResponse> list(@ParameterObject ServiceOrderQuery query);

    @Operation(
            summary = "Search service orders",
            description =
                    "AP-XXXX finds the device, OS-XXXX or XXXX the order, other text is fuzzy over"
                            + " customer, type, brand, model, label and serial number.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Service orders found")
    @GetMapping("/search")
    PageResponse<ServiceOrderSummaryResponse> search(@ParameterObject ServiceOrderQuery query);

    @Operation(summary = "Service order statistics", description = "Operational dashboard counts.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Statistics computed")
    @GetMapping("/statistics")
    DeviceStatisticsOutputDtoRecord statistics();

    @Operation(summary = "Find service order", description = "Full order with device history.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Service order found")
    @GetMapping("/{id}")
    ServiceOrderResponse find(@Parameter(description = "Order id") @PathVariable("id") int id);

    @Operation(summary = "Update service order", description = "Partial update of an open order.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Service order updated")
    @PatchMapping("/{id}")
    ServiceOrderResponse patch(
            @Parameter(description = "Order id") @PathVariable("id") int id,
            @RequestBody @Valid ServiceOrderUpdateRequest request);

    @Operation(
            summary = "Correct departure date",
            description = "Manual correction of the departure date of a closed order.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Departure date corrected")
    @PatchMapping("/{id}/departure-date")
    ServiceOrderResponse correctDepartureDate(
            @Parameter(description = "Order id") @PathVariable("id") int id,
            @RequestBody @Valid ServiceOrderDepartureDateRequest request);

    @Operation(summary = "Change status", description = "Closed orders answer 409.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Status changed")
    @PatchMapping("/{id}/status")
    ServiceOrderResponse changeStatus(
            @Parameter(description = "Order id") @PathVariable("id") int id,
            @RequestBody @Valid ServiceOrderStatusRequest request);

    @Operation(
            summary = "Undo closing",
            description = "Reverts ENTREGUE/DESCARTADO within the configured window.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Closing undone")
    @PostMapping("/{id}/undo-close")
    ServiceOrderResponse undoClose(@Parameter(description = "Order id") @PathVariable("id") int id);

    @Operation(summary = "Set urgency", description = "Idempotent; blocked on closed orders.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Urgency set")
    @PatchMapping("/{id}/urgency")
    ServiceOrderResponse setUrgency(
            @Parameter(description = "Order id") @PathVariable("id") int id,
            @RequestBody @Valid ServiceOrderUrgencyRequest request);

    @Operation(
            summary = "Set revision",
            description =
                    "Idempotent; optionally links the delivered origin order. Revision clears the"
                            + " chargeable values and may answer warranty warnings.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Revision set")
    @PatchMapping("/{id}/revision")
    ServiceOrderResponse setRevision(
            @Parameter(description = "Order id") @PathVariable("id") int id,
            @RequestBody @Valid ServiceOrderRevisionRequest request);
}
