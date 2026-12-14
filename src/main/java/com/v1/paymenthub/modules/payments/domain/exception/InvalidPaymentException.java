package com.v1.paymenthub.modules.payments.domain.exception;

import com.v1.paymenthub.sharedkernel.exception.DomainException;

public final class InvalidPaymentException extends DomainException {
    public InvalidPaymentException(String message) {
        super(message);
    }
}