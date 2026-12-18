package com.tproject.workshop.exception;

import com.tproject.workshop.errorhandling.ErrorCode;
import java.io.Serial;

/** Global daily label scan limit reached (HTTP 429 with {@code Retry-After}). */
public class LabelScanDailyLimitException extends DomainException {

    @Serial private static final long serialVersionUID = 1L;

    private final long retryAfterSeconds;

    public LabelScanDailyLimitException(long retryAfterSeconds) {
        super(
                ErrorCode.LABEL_SCAN_DAILY_LIMIT_REACHED,
                "O limite diário de leituras de etiqueta foi atingido");
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
