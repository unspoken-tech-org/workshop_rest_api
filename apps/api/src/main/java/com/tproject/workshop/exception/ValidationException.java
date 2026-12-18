package com.tproject.workshop.exception;

import com.tproject.workshop.errorhandling.ErrorCode;

/** Client-side validation failure that maps to HTTP 400 {@code erro.validacao}. */
public class ValidationException extends DomainException {

    public ValidationException(String message) {
        super(ErrorCode.VALIDATION_ERROR, message);
    }
}
