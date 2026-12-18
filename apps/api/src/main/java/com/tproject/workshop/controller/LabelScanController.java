package com.tproject.workshop.controller;

import com.tproject.workshop.dto.labelscan.LabelScanResponse;
import com.tproject.workshop.dto.labelscan.LabelScanSampleResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.multipart.MultipartFile;

@PreAuthorize("hasAnyRole('ADMIN', 'SERVICE')")
@RequestMapping("/v1/label-scans")
@Tag(name = "Label Scans", description = "Equipment label reading for the new device form (A1)")
public interface LabelScanController {

    @Operation(
            summary = "Read an equipment label",
            description =
                    "Extracts brand, model, type, serial and voltage from one WebP/JPEG photo"
                            + " (max 900 KiB) and matches them against the catalog and the"
                            + " customer's devices. Always 201, without Location.")
    @ApiResponse(responseCode = "201", description = "Label scan result")
    @ApiResponse(responseCode = "400", description = "Invalid customerId or image")
    @ApiResponse(responseCode = "404", description = "Customer not found")
    @ApiResponse(responseCode = "413", description = "Image larger than 900 KiB")
    @ApiResponse(responseCode = "415", description = "Image is not WebP or JPEG")
    @ApiResponse(responseCode = "429", description = "Daily limit reached (Retry-After)")
    @ApiResponse(responseCode = "503", description = "Label extraction unavailable")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    LabelScanResponse create(
            @Parameter(
                            description = "Customer that owns the device",
                            example = "15",
                            schema = @Schema(type = "integer", format = "int32"))
                    @RequestParam(value = "customerId", required = false)
                    String customerId,
            @Parameter(description = "Label photo (WebP or JPEG, max 900 KiB)")
                    @RequestPart(value = "image", required = false)
                    MultipartFile image);

    @Operation(
            summary = "Save the opt-in failure sample of a label scan",
            description =
                    "Stores the same photo for benchmark hard cases when the scan had a quality"
                            + " issue or an empty extraction. Idempotent per scanId.")
    @ApiResponse(responseCode = "200", description = "Sample saved (or already saved)")
    @ApiResponse(responseCode = "400", description = "Malformed scanId or invalid image")
    @ApiResponse(responseCode = "404", description = "Label scan not found")
    @ApiResponse(responseCode = "409", description = "Scan not eligible for a sample")
    @ApiResponse(responseCode = "413", description = "Image larger than 900 KiB")
    @ApiResponse(responseCode = "415", description = "Image is not WebP or JPEG")
    @ApiResponse(responseCode = "502", description = "Photo storage unavailable")
    @PutMapping(path = "/{scanId}/sample", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    LabelScanSampleResponse saveSample(
            @Parameter(description = "Label scan identifier (UUID)") @PathVariable("scanId")
                    String scanId,
            @Parameter(description = "Label photo (WebP or JPEG, max 900 KiB)")
                    @RequestPart(value = "image", required = false)
                    MultipartFile image);
}
