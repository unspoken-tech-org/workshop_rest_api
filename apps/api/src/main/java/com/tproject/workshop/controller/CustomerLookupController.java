package com.tproject.workshop.controller;

import com.tproject.workshop.config.openapi.ApiGlobalResponses;
import com.tproject.workshop.dto.PageResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceSummaryResponse;
import com.tproject.workshop.dto.customerdevice.CustomerLookupResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@PreAuthorize("hasAnyRole('ADMIN', 'SERVICE')")
@RequestMapping("/v1/customers")
@Tag(
        name = "Customer Devices",
        description = "Unified counter lookup and customer physical devices listing")
public interface CustomerLookupController {

    @Operation(
            summary = "List physical devices of a customer",
            description =
                    "Returns all physical devices owned by the customer with last order summary, warranty status, disposed/open-order flags, and duplicate candidates.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Customer physical devices retrieved")
    @GetMapping("/{customerId}/devices")
    List<CustomerDeviceSummaryResponse> listCustomerDevices(
            @Parameter(description = "Customer identifier") @PathVariable("customerId")
                    int customerId);

    @Operation(
            summary = "Unified counter lookup",
            description =
                    "Resolves AP-XXXX (physical device), OS-XXXX (service order), pure digits (order first, then phone/CPF/CNPJ), or customer name text into paginated customers.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Lookup results retrieved")
    @GetMapping("/lookup")
    PageResponse<CustomerLookupResponse> lookup(
            @Parameter(description = "Search query: AP-XXXX, OS-XXXX, digits, CPF/CNPJ, or name")
                    @RequestParam(name = "q", required = false)
                    String query,
            @Parameter(description = "Zero-based page index")
                    @RequestParam(name = "page", defaultValue = "0")
                    int page,
            @Parameter(description = "Page size (1 to 100)")
                    @RequestParam(name = "size", defaultValue = "20")
                    int size);
}
