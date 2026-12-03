package com.tproject.workshop.controller;

import com.tproject.workshop.config.openapi.ApiGlobalResponses;
import com.tproject.workshop.dto.contact.CustomerContactOutputDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

@PreAuthorize("hasAnyRole('ADMIN', 'SERVICE')")
@Tag(
        name = "Customer Contacts",
        description = "Track customer outreach and technician follow-ups for devices")
@RequestMapping("/v1/customer-contacts")
public interface CustomerContactsController {

    @Operation(
            summary = "Mark failed automatic contact as sent manually",
            description =
                    "Fallback for an automatic WhatsApp notification that failed (deliveryStatus FAILED): "
                            + "the message was sent manually (e.g. wa.me), so the contact becomes MANUAL, "
                            + "stops being automated and counts as the order's latest contact.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Contact marked as sent manually")
    @PostMapping("/{id}/mark-sent")
    @ResponseStatus(HttpStatus.OK)
    CustomerContactOutputDto markSentManually(
            @Parameter(description = "Contact identifier") @PathVariable("id") int id);
}
