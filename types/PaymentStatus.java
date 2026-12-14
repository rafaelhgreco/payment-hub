package com.v1.paymenthub.sharedkernel.enum;

/**
 * Shared payment status enum for cross-module use.
 * Transition logic lives in modules/payments/domain/model/PaymentStatus.java
 */
public enum PaymentStatus {
    RECEIVED,
    UNDER_REVIEW,
    CONFIRMED,
    FAILED;

    // Transition logic intentionally omitted from sharedkernel.
    // Use modules.payments.domain.model.PaymentStatus for domain logic.
}