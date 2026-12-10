package com.tproject.workshop.controller;

import com.tproject.workshop.config.openapi.ApiGlobalResponses;
import com.tproject.workshop.dto.photo.PhotoUploadIntentRequest;
import com.tproject.workshop.dto.photo.PhotoUploadIntentResponse;
import com.tproject.workshop.dto.photo.ServiceOrderPhotoListResponse;
import com.tproject.workshop.dto.photo.ServiceOrderPhotoResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;

@PreAuthorize("hasAnyRole('ADMIN', 'SERVICE')")
@Tag(name = "Service Order Photos", description = "Photos of a service order (up to 8)")
@RequestMapping("/v1/service-orders/{id}/photos")
public interface ServiceOrderPhotoController {

    @Operation(
            summary = "Start photo upload",
            description =
                    "Creates a pending photo and returns presigned PUTs for the full-size file and"
                            + " the thumbnail (valid 10 minutes). Up to 8 photos per order count:"
                            + " confirmed ones plus pending ones created in the last 10 minutes."
                            + " Closed orders answer 409 service-order.closed. Honours"
                            + " Idempotency-Key.")
    @ApiGlobalResponses
    @Parameter(
            name = "Idempotency-Key",
            in = ParameterIn.HEADER,
            required = false,
            schema = @Schema(type = "string", maxLength = 255),
            description =
                    "Optional. Repeating the request with the same key and body returns the first"
                            + " response without creating another pending photo (24h).")
    @ApiResponse(responseCode = "201", description = "Pending photo created")
    @ApiResponse(
            responseCode = "409",
            description =
                    "service-order.photo-limit-reached, service-order.closed, or the same"
                            + " Idempotency-Key still in progress",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(
            responseCode = "422",
            description = "Idempotency-Key reused with a different request body",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(
            responseCode = "502",
            description = "photo-storage.unavailable (no pending photo is kept)",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PhotoUploadIntentResponse createUploadIntent(
            @Parameter(description = "Order id") @PathVariable("id") int id,
            @RequestBody @Valid PhotoUploadIntentRequest request);

    @Operation(
            summary = "Confirm photo upload",
            description =
                    "Checks that both files exist in the storage with the declared size and content"
                            + " type and confirms the photo. Confirming again answers the same"
                            + " item. A pending photo older than 10 minutes re-checks the limit;"
                            + " the upload check (422) runs before the limit check (409)."
                            + " Uploads started before the order was closed can still be"
                            + " confirmed.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "200", description = "Photo confirmed")
    @ApiResponse(
            responseCode = "409",
            description = "service-order.photo-limit-reached",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(
            responseCode = "422",
            description =
                    "service-order.photo-upload-invalid: a file is missing or differs from the"
                            + " declared size or content type (the photo stays pending)",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(
            responseCode = "502",
            description = "photo-storage.unavailable",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping("/{photoId}/confirm")
    ServiceOrderPhotoResponse confirm(
            @Parameter(description = "Order id") @PathVariable("id") int id,
            @Parameter(description = "Photo id") @PathVariable("photoId") long photoId);

    @Operation(
            summary = "Delete photo",
            description =
                    "Deletes both files from the storage and then the photo. Works in any order"
                            + " status. Deleting a confirmed photo needs technicianId and writes"
                            + " photo_deleted to the order history (old value = category, new"
                            + " value = photo UUID, author = technician); deleting a pending photo"
                            + " (cancelled upload) ignores technicianId and writes no history.")
    @ApiGlobalResponses
    @ApiResponse(responseCode = "204", description = "Photo deleted")
    @ApiResponse(
            responseCode = "502",
            description = "photo-storage.unavailable (the photo is kept; retrying is safe)",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)))
    @DeleteMapping("/{photoId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(
            @Parameter(description = "Order id") @PathVariable("id") int id,
            @Parameter(description = "Photo id") @PathVariable("photoId") long photoId,
            @Parameter(
                            description =
                                    "Technician deleting the photo; required for a confirmed photo")
                    @RequestParam(value = "technicianId", required = false)
                    Integer technicianId);

    @Operation(
            summary = "List photos",
            description =
                    "Confirmed photos (ENTRADA, DEFEITO, PRONTO, then createdAt, id) with presigned"
                            + " GETs, plus the trail of deleted photos (most recent first). The"
                            + " ETag covers photo ids/status and deletions, not the URLs: send it"
                            + " back in If-None-Match to get 304 while nothing changed.")
    @ApiGlobalResponses
    @Parameter(
            name = "If-None-Match",
            in = ParameterIn.HEADER,
            required = false,
            schema = @Schema(type = "string"),
            description = "ETag of a previous listing; equal answers 304 without body.")
    @ApiResponse(responseCode = "200", description = "Photos of the order (ETag header set)")
    @ApiResponse(responseCode = "304", description = "Not modified (ETag header set, no body)")
    @GetMapping
    ResponseEntity<ServiceOrderPhotoListResponse> list(
            @Parameter(description = "Order id") @PathVariable("id") int id,
            @Parameter(hidden = true) @RequestHeader(value = "If-None-Match", required = false)
                    String ifNoneMatch);
}
