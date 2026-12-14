package com.v1.paymenthub.modules.payments.application.port.in;

import com.v1.paymenthub.sharedkernel.model.PaymentId;
import com.v1.paymenthub.modules.payments.domain.model.types.PaymentStatus;

public record ReceivePaymentResult(
        PaymentId paymentId,
        PaymentStatus status,
        boolean duplicate) {
}