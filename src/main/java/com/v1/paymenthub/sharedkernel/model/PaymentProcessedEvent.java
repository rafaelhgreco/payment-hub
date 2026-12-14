package com.v1.paymenthub.sharedkernel.model;

import com.v1.paymenthub.sharedkernel.types.PaymentStatus;
import java.time.Instant;

/**
 * Immutable domain event for cross-module communication.
 * Published when a payment is processed.
 */
public record PaymentProcessedEvent(
        PaymentId paymentId,
        String provider,
        String externalId,
        Money money,
        PaymentStatus status,
        Instant occurredAt
) {
    // No behavior in sharedkernel - only data carrier for event integration
}