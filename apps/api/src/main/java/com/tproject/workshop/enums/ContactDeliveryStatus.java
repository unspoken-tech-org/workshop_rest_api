package com.tproject.workshop.enums;

/**
 * Status de entrega de um contato ao cliente. {@code MANUAL} é o padrão dos registros anteriores
 * aos envios automáticos (e de todo contato digitado por um técnico).
 */
public enum ContactDeliveryStatus {
    SENT,
    FAILED,
    MANUAL
}
