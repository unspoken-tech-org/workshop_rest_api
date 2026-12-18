package com.tproject.workshop.exception;

import com.tproject.workshop.errorhandling.ErrorCode;
import java.io.Serial;

/** Label scan domain failures with their literal contract codes (A1). */
public class LabelScanException extends DomainException {

    @Serial private static final long serialVersionUID = 1L;

    private LabelScanException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public static LabelScanException alreadyUsed() {
        return new LabelScanException(
                ErrorCode.LABEL_SCAN_ALREADY_USED, "A leitura de etiqueta já foi utilizada");
    }

    public static LabelScanException sampleNotEligible() {
        return new LabelScanException(
                ErrorCode.LABEL_SCAN_SAMPLE_NOT_ELIGIBLE,
                "A leitura de etiqueta não é elegível para amostra");
    }

    public static LabelScanException unsupportedMedia() {
        return new LabelScanException(
                ErrorCode.LABEL_SCAN_UNSUPPORTED_MEDIA, "A imagem deve ser WebP ou JPEG");
    }

    public static LabelScanException extractionUnavailable() {
        return new LabelScanException(
                ErrorCode.LABEL_EXTRACTION_UNAVAILABLE,
                "A leitura de etiqueta está indisponível no momento");
    }
}
