package com.v1.paymenthub.modules.payments.application.port.in;

public interface ReceivePaymentUseCase {

    ReceivePaymentResult execute(ReceivePaymentCommand command);
}