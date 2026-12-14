package com.v1.paymenthub.sharedkernel.exception;

public final class InvalidMoneyException extends DomainException {
    public InvalidMoneyException(String message) {
        super(message);
    }
}