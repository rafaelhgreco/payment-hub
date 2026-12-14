package com.v1.paymenthub.modules.payments.domain.exception;

import com.v1.paymenthub.sharedkernel.exception.DomainException;

public final class IllegalPaymentTransitionException extends DomainException {
    public IllegalPaymentTransitionException(String message) {
        super(message);
    }
}