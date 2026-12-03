package com.tproject.workshop.controller;

import com.tproject.workshop.config.openapi.ApiGlobalResponses;
import com.tproject.workshop.dto.notification.NotificationTemplateResponse;
import com.tproject.workshop.dto.notification.NotificationTemplateUpdateRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

@PreAuthorize("hasAnyRole('ADMIN', 'SERVICE')")
@Tag(
        name = "Notification Templates",
        description = "Edit the messages sent automatically when a service order changes")
@RequestMapping("/v1/notification-templates")
public interface NotificationTemplateController {

    @Operation(
            summary = "List notification templates",
            description = "Returns every notification template with its current and default body.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Templates retrieved successfully")
    @GetMapping
    @ResponseStatus(HttpStatus.OK)
    List<NotificationTemplateResponse> list();

    @Operation(
            summary = "Find a notification template",
            description = "Returns a single notification template by its stable key.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Template retrieved successfully")
    @GetMapping("/{key}")
    @ResponseStatus(HttpStatus.OK)
    NotificationTemplateResponse find(
            @Parameter(description = "Template key", example = "SERVICE_ORDER_CREATED")
                    @PathVariable("key")
                    String key);

    @Operation(
            summary = "Update a notification template",
            description =
                    "Edits the body, toggles automatic notifications, or restores the default body. "
                            + "Absent fields stay unchanged.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Template updated successfully")
    @PutMapping(path = "/{key}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.OK)
    NotificationTemplateResponse update(
            @Parameter(description = "Template key", example = "SERVICE_ORDER_CREATED")
                    @PathVariable("key")
                    String key,
            @Valid @RequestBody NotificationTemplateUpdateRequest request);
}
