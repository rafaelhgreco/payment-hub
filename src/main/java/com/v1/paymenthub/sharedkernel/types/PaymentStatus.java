package com.v1.paymenthub.sharedkernel.types;

/**
 * Shared payment status enum for cross-module use.
 * Transition logic lives in modules/payments/domain/model/types/PaymentStatus.java
 */
public enum PaymentStatus {
    RECEIVED,
    UNDER_REVIEW,
    CONFIRMED,
    FAILED;

    // Transition logic intentionally omitted from sharedkernel.
    // Use modules.payments.domain.model.types.PaymentStatus for domain logic.
}