package com.v1.paymenthub.modules.payments.domain.event;

import com.v1.paymenthub.modules.payments.domain.model.Payment;
import com.v1.paymenthub.modules.payments.domain.model.types.PaymentStatus;
import com.v1.paymenthub.sharedkernel.model.PaymentId;
import com.v1.paymenthub.sharedkernel.model.Money;
// SharedPaymentProcessedEvent imported via fully qualified name in toSharedKernel()

import java.time.Instant;

/**
 * Domain event for payment processed.
 * Uses sharedkernel record for cross-module communication.
 */
public record PaymentProcessedEvent(
        PaymentId paymentId,
        String provider,
        String externalId,
        Money money,
        PaymentStatus status,
        Instant occurredAt
) {
    public static PaymentProcessedEvent from(Payment payment) {
        return new PaymentProcessedEvent(
                payment.getId(),
                payment.getProvider(),
                payment.getExternalId(),
                payment.getMoney(),
                payment.getStatus(),
                payment.getUpdatedAt());
    }

    /**
     * Converts to sharedkernel event for publishing.
     */
    public com.v1.paymenthub.sharedkernel.model.PaymentProcessedEvent toSharedKernel() {
        return new com.v1.paymenthub.sharedkernel.model.PaymentProcessedEvent(
                paymentId, provider, externalId, money, status.toSharedKernel(), occurredAt);
    }
}