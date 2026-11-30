package com.tproject.workshop.dto.device;

import com.tproject.workshop.utils.filter_utils.Ordenation;
import com.tproject.workshop.utils.filter_utils.OrderByDirection;
import com.tproject.workshop.validation.PageBounds;
import com.tproject.workshop.validation.ValidPageNumber;
import com.tproject.workshop.validation.ValidPageSize;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import java.util.List;

public record DeviceSearchParam(
        @Schema(
                        description =
                                "Full-text search query across type, brand, model, and customer name",
                        example = "samsung")
                @Size(max = 200, message = "A query de busca deve ter no máximo 200 caracteres")
                String searchQuery,
        @Schema(description = "Device ID filter", example = "1") Integer deviceId,
        @Schema(description = "Customer phone number filter", example = "11999887766")
                String customerPhone,
        @Schema(description = "Customer CPF or CNPJ filter", example = "52998224725")
                String customerCpf,
        @Schema(
                        description = "List of device status filters",
                        example = "[\"NOVO\",\"EM_ANDAMENTO\"]")
                @Size(max = 8, message = "No máximo 8 status por consulta")
                List<String> status,
        @Schema(description = "Filter by urgency flag", example = "true") Boolean urgency,
        @Schema(description = "Filter by revision flag", example = "false") Boolean revision,
        @Schema(
                        description = "Start date for entry date range (yyyy-MM-dd)",
                        example = "2026-01-01")
                String initialEntryDate,
        @Schema(description = "End date for entry date range (yyyy-MM-dd)", example = "2026-06-10")
                String finalEntryDate,
        @Schema(description = "Page number (0-based)", example = "0") @ValidPageNumber Integer page,
        @Schema(description = "Page size", example = "15") @ValidPageSize Integer size,
        @Schema(description = "Ordering configuration (field and direction)")
                Ordenation ordenation) {
    public DeviceSearchParam {
        if (status == null) status = List.of();
        page = PageBounds.normalizePage(page);
        size = PageBounds.normalizeSize(size);
        if (ordenation == null) ordenation = new Ordenation("entry_date", OrderByDirection.DESC);
        if (searchQuery != null && searchQuery.isBlank()) searchQuery = null;
    }
}
