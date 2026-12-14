package com.v1.paymenthub.modules.payments.domain.model.types;

// SharedPaymentStatus referenced via fully qualified name in toSharedKernel()

/**
 * Payment status with domain transition logic.
 * The sharedkernel enum only holds the values; this class adds behavior.
 */
public enum PaymentStatus {
    RECEIVED,
    UNDER_REVIEW,
    CONFIRMED,
    FAILED;

    public boolean canTransitionTo(PaymentStatus target) {
        return switch (this) {
            case RECEIVED -> target == UNDER_REVIEW || target == CONFIRMED || target == FAILED;
            case UNDER_REVIEW -> target == CONFIRMED || target == FAILED;
            case CONFIRMED, FAILED -> false;
        };
    }

    /**
     * Converts to sharedkernel enum for cross-module use.
     */
    public com.v1.paymenthub.sharedkernel.types.PaymentStatus toSharedKernel() {
        return com.v1.paymenthub.sharedkernel.types.PaymentStatus.valueOf(this.name());
    }
}