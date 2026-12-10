package com.tproject.workshop.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.tproject.workshop.exception.BadRequestException;

public enum CatalogKind {
    TYPE,
    BRAND,
    MODEL;

    @JsonCreator
    public static CatalogKind fromString(String value) {
        for (CatalogKind kind : values()) {
            if (kind.name().equals(value)) {
                return kind;
            }
        }
        throw new BadRequestException(
                "Tipo de cadastro \"%s\" não é válido. Valores aceitos: TYPE, BRAND, MODEL", value);
    }
}
