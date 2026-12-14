package com.tproject.workshop.exception;

import com.tproject.workshop.errorhandling.ErrorCode;
import java.io.Serial;

/** Business rule failures of the service order photos. */
public class ServiceOrderPhotoException extends DomainException {

    @Serial private static final long serialVersionUID = 1L;

    private ServiceOrderPhotoException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    /** HTTP 409 {@code service-order.photo-limit-reached}. */
    public static ServiceOrderPhotoException limitReached(int orderId, int limit) {
        return new ServiceOrderPhotoException(
                ErrorCode.PHOTO_LIMIT_REACHED,
                String.format(
                        "A OS %d já tem %d fotos. Exclua uma foto para enviar outra.",
                        orderId, limit));
    }

    /** HTTP 422 {@code service-order.photo-upload-invalid}: the stored objects do not match. */
    public static ServiceOrderPhotoException uploadInvalid(long photoId) {
        return new ServiceOrderPhotoException(
                ErrorCode.PHOTO_UPLOAD_INVALID,
                String.format(
                        "O envio da foto %d não foi concluído ou não confere com o declarado."
                                + " Envie a foto novamente.",
                        photoId));
    }

    /** HTTP 400 {@code erro.validacao}: the technician of the request does not exist. */
    public static ServiceOrderPhotoException technicianNotFound(int technicianId) {
        return new ServiceOrderPhotoException(
                ErrorCode.VALIDATION_ERROR,
                String.format("O técnico %d não foi encontrado", technicianId));
    }

    /** HTTP 400 {@code erro.validacao}: deleting a confirmed photo needs its author. */
    public static ServiceOrderPhotoException technicianRequired() {
        return new ServiceOrderPhotoException(
                ErrorCode.VALIDATION_ERROR,
                "Informe o técnico (technicianId) para excluir uma foto confirmada");
    }
}
