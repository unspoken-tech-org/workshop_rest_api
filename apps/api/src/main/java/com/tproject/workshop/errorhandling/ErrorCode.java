package com.tproject.workshop.errorhandling;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    ACCESS_DENIED("auth.access.denied", HttpStatus.FORBIDDEN, "Acesso Negado"),
    AUTHENTICATION_REQUIRED("authentication.required", HttpStatus.UNAUTHORIZED, "Não Autenticado"),
    INVALID_API_KEY("auth.invalid.api.key", HttpStatus.UNAUTHORIZED, "API Key Inválida"),
    INVALID_TOKEN("auth.invalid.token", HttpStatus.UNAUTHORIZED, "Token Inválido"),
    TOKEN_EXPIRED("auth.token.expired", HttpStatus.UNAUTHORIZED, "Token Expirado"),
    API_KEY_DEVICE_BOUND("auth.api_key.device.bound", HttpStatus.CONFLICT, "API Key Vinculada"),
    ENTITY_NOT_FOUND(
            "entity.not.found.for.request", HttpStatus.NOT_FOUND, "Entidade não encontrada"),
    BAD_REQUEST("requisicao.invalida", HttpStatus.BAD_REQUEST, "Requisição Inválida"),
    VALIDATION_ERROR("erro.validacao", HttpStatus.BAD_REQUEST, "Erro de Validação"),
    RESOURCE_CONFLICT("recurso.conflito", HttpStatus.CONFLICT, "Conflito de Recurso"),
    VERSION_CONFLICT("recurso.conflito.versao", HttpStatus.CONFLICT, "Conflito de Versão"),
    SERVICE_ORDER_CLOSED("service-order.closed", HttpStatus.CONFLICT, "OS Encerrada"),
    SERVICE_ORDER_NOT_CLOSED("service-order.not-closed", HttpStatus.CONFLICT, "OS Não Encerrada"),
    UNDO_CLOSE_EXPIRED(
            "service-order.undo-window-expired",
            HttpStatus.CONFLICT,
            "Prazo para Desfazer Encerrado"),
    CUSTOMER_DEVICE_HAS_OPEN_ORDER(
            "customer-device.has-open-order", HttpStatus.CONFLICT, "Aparelho com OS Aberta"),
    NO_PREVIOUS_DELIVERED_ORDER(
            "service-order.no-previous-delivered-order",
            HttpStatus.CONFLICT,
            "Aparelho sem OS Entregue"),
    REVISION_NOT_CHARGEABLE(
            "service-order.revision-not-chargeable", HttpStatus.CONFLICT, "Revisão sem Cobrança"),
    SERVICE_ORDER_HAS_PAYMENTS(
            "service-order.has-payments", HttpStatus.CONFLICT, "OS com Pagamentos"),
    SERVICE_ORDER_HAS_SUBSEQUENT_ORDER(
            "service-order.has-subsequent-order", HttpStatus.CONFLICT, "OS Posterior no Aparelho"),
    DEPARTURE_DATE_NOT_ALLOWED_OPEN(
            "service-order.departure-date-not-allowed-open",
            HttpStatus.BAD_REQUEST,
            "Data de Saída em OS Aberta"),
    CUSTOMER_DEVICE_DISPOSED(
            "customer-device.disposed", HttpStatus.CONFLICT, "Aparelho Descartado"),
    CUSTOMER_DEVICE_MERGE_DIFFERENT_CUSTOMER(
            "customer-device.merge-different-customer",
            HttpStatus.CONFLICT,
            "Aparelhos de Clientes Diferentes"),
    CUSTOMER_DEVICE_MERGE_OVERLAPPING_ORDERS(
            "customer-device.merge-overlapping-orders",
            HttpStatus.CONFLICT,
            "Passagens Sobrepostas"),
    CUSTOMER_DEVICE_MERGE_DISPOSED_NOT_LAST(
            "customer-device.merge-disposed-not-last",
            HttpStatus.CONFLICT,
            "Descarte Fora de Ordem Cronológica"),
    IDEMPOTENCY_KEY_REUSED(
            "idempotency.key.reused",
            HttpStatus.UNPROCESSABLE_ENTITY,
            "Idempotency-Key Reutilizada"),
    IDEMPOTENCY_REQUEST_IN_PROGRESS(
            "idempotency.request.in.progress", HttpStatus.CONFLICT, "Requisição em Processamento"),
    PHOTO_LIMIT_REACHED(
            "service-order.photo-limit-reached", HttpStatus.CONFLICT, "Limite de Fotos Atingido"),
    PHOTO_UPLOAD_INVALID(
            "service-order.photo-upload-invalid",
            HttpStatus.UNPROCESSABLE_ENTITY,
            "Envio de Foto Inválido"),
    PHOTO_STORAGE_UNAVAILABLE(
            "photo-storage.unavailable",
            HttpStatus.BAD_GATEWAY,
            "Armazenamento de Fotos Indisponível"),
    LABEL_SCAN_ALREADY_USED(
            "label-scan.already-used", HttpStatus.CONFLICT, "Leitura de Etiqueta Já Utilizada"),
    LABEL_SCAN_SAMPLE_NOT_ELIGIBLE(
            "label-scan.sample-not-eligible",
            HttpStatus.CONFLICT,
            "Amostra de Leitura Não Elegível"),
    LABEL_SCAN_UNSUPPORTED_MEDIA(
            "label-scan.unsupported-media",
            HttpStatus.UNSUPPORTED_MEDIA_TYPE,
            "Mídia de Leitura Não Suportada"),
    LABEL_SCAN_DAILY_LIMIT_REACHED(
            "label-scan.daily-limit-reached",
            HttpStatus.TOO_MANY_REQUESTS,
            "Limite Diário de Leituras Atingido"),
    LABEL_EXTRACTION_UNAVAILABLE(
            "label-extraction.unavailable",
            HttpStatus.SERVICE_UNAVAILABLE,
            "Extração de Etiqueta Indisponível"),
    PAYLOAD_TOO_LARGE("payload.too.large", HttpStatus.PAYLOAD_TOO_LARGE, "Payload muito grande"),
    DATABASE_ERROR("database.error", HttpStatus.INTERNAL_SERVER_ERROR, "Erro de Banco de Dados"),
    INTERNAL_SERVER_ERROR(
            "internal.server.error", HttpStatus.INTERNAL_SERVER_ERROR, "Erro Interno");

    private final String code;
    private final HttpStatus status;
    private final String title;

    ErrorCode(String code, HttpStatus status, String title) {
        this.code = code;
        this.status = status;
        this.title = title;
    }

    public String code() {
        return code;
    }

    public HttpStatus status() {
        return status;
    }

    public String title() {
        return title;
    }
}
