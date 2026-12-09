package com.tproject.workshop.dto.catalog;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.tproject.workshop.enums.CatalogKind;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CatalogSimilarRequest(
        @Schema(description = "Catalog to look in", example = "BRAND")
                @NotNull(message = "O tipo de cadastro é obrigatório")
                CatalogKind kind,
        @Schema(description = "Name about to be created", example = "eletroluxx")
                @NotBlank(message = "O nome é obrigatório")
                @Size(max = 200, message = "O nome deve ter no máximo 200 caracteres")
                String name,
        @Schema(description = "Brand of the model; required for MODEL, ignored otherwise")
                Integer brandId) {

    @JsonIgnore
    @AssertTrue(message = "A marca é obrigatória para modelos")
    public boolean isBrandGivenForModel() {
        return kind != CatalogKind.MODEL || brandId != null;
    }
}
