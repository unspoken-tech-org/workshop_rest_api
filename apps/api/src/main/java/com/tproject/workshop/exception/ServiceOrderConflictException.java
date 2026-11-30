package com.tproject.workshop.exception;

import com.tproject.workshop.errorhandling.ErrorCode;
import java.io.Serial;

/** Business rule conflicts of service orders and physical devices (HTTP 409). */
public class ServiceOrderConflictException extends DomainException {

    @Serial private static final long serialVersionUID = 1L;

    private ServiceOrderConflictException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public static ServiceOrderConflictException closed(int orderId) {
        return new ServiceOrderConflictException(
                ErrorCode.SERVICE_ORDER_CLOSED,
                String.format(
                        "A OS %d está encerrada e não pode ser alterada. Abra uma nova OS para o aparelho.",
                        orderId));
    }

    public static ServiceOrderConflictException notClosed(int orderId) {
        return new ServiceOrderConflictException(
                ErrorCode.SERVICE_ORDER_NOT_CLOSED,
                String.format("A OS %d não está encerrada.", orderId));
    }

    public static ServiceOrderConflictException undoCloseExpired(int orderId) {
        return new ServiceOrderConflictException(
                ErrorCode.UNDO_CLOSE_EXPIRED,
                String.format(
                        "O prazo para desfazer o encerramento da OS %d acabou. Abra uma nova OS para o aparelho.",
                        orderId));
    }

    public static ServiceOrderConflictException disposed(int customerDeviceId) {
        return new ServiceOrderConflictException(
                ErrorCode.CUSTOMER_DEVICE_DISPOSED,
                String.format(
                        "O aparelho AP-%d foi descartado e não pode receber uma nova OS.",
                        customerDeviceId));
    }

    public static ServiceOrderConflictException hasOpenOrder(int customerDeviceId) {
        return new ServiceOrderConflictException(
                ErrorCode.CUSTOMER_DEVICE_HAS_OPEN_ORDER,
                String.format(
                        "O aparelho AP-%d já possui uma OS aberta. Continue o atendimento por ela.",
                        customerDeviceId));
    }

    public static ServiceOrderConflictException noPreviousDeliveredOrder(int customerDeviceId) {
        return new ServiceOrderConflictException(
                ErrorCode.NO_PREVIOUS_DELIVERED_ORDER,
                String.format(
                        "O aparelho AP-%d não possui OS entregue anterior para abrir revisão.",
                        customerDeviceId));
    }

    public static ServiceOrderConflictException revisionNotChargeable(int orderId) {
        return new ServiceOrderConflictException(
                ErrorCode.REVISION_NOT_CHARGEABLE,
                String.format(
                        "A OS %d é revisão e não recebe cobrança. Desmarque a revisão para cobrar.",
                        orderId));
    }

    public static ServiceOrderConflictException hasPayments(int orderId) {
        return new ServiceOrderConflictException(
                ErrorCode.SERVICE_ORDER_HAS_PAYMENTS,
                String.format(
                        "A OS %d já possui pagamentos. Remova-os antes de marcar a revisão.",
                        orderId));
    }

    public static ServiceOrderConflictException hasSubsequentOrder(int orderId) {
        return new ServiceOrderConflictException(
                ErrorCode.SERVICE_ORDER_HAS_SUBSEQUENT_ORDER,
                String.format(
                        "O aparelho da OS %d já tem outra OS aberta ou posterior; o encerramento não pode ser desfeito.",
                        orderId));
    }

    public static ServiceOrderConflictException departureDateNotAllowedOpen(int orderId) {
        return new ServiceOrderConflictException(
                ErrorCode.DEPARTURE_DATE_NOT_ALLOWED_OPEN,
                String.format(
                        "A data de saída da OS %d só é registrada ao encerrar a OS.", orderId));
    }

    public static ServiceOrderConflictException mergeDifferentCustomer(int targetId, int sourceId) {
        return new ServiceOrderConflictException(
                ErrorCode.CUSTOMER_DEVICE_MERGE_DIFFERENT_CUSTOMER,
                String.format(
                        "Não é possível unificar AP-%d em AP-%d: pertencem a clientes diferentes.",
                        sourceId, targetId));
    }

    public static ServiceOrderConflictException mergeOverlappingOrders(int deviceA, int deviceB) {
        return new ServiceOrderConflictException(
                ErrorCode.CUSTOMER_DEVICE_MERGE_OVERLAPPING_ORDERS,
                String.format(
                        "Não é possível unificar: AP-%d e AP-%d estiveram na oficina ao mesmo tempo.",
                        deviceA, deviceB));
    }

    public static ServiceOrderConflictException mergeDisposedNotLast(int disposedOrderId) {
        return new ServiceOrderConflictException(
                ErrorCode.CUSTOMER_DEVICE_MERGE_DISPOSED_NOT_LAST,
                String.format(
                        "Não é possível unificar: a OS %d (DESCARTADO) precisa ser a última passagem cronológica.",
                        disposedOrderId));
    }
}
