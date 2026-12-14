package com.v1.paymenthub.sharedkernel.model;

import com.v1.paymenthub.sharedkernel.types.PaymentStatus;
import java.time.Instant;

/**
 * Immutable reference representation of a Payment for sharedkernel.
 * This record contains only the data needed for cross-module communication.
 * The full domain entity with behavior lives in modules/payments/domain/model/Payment.java
 */
public record Payment(
        PaymentId id,
        String provider,
        String externalId,
        Money money,
        PaymentStatus status,
        Instant receivedAt,
        Instant updatedAt
) {
    // No behavior in sharedkernel - only data carrier for integration
}