package com.v1.paymenthub.modules.payments.adapter.in.web;

import com.v1.paymenthub.sharedkernel.model.PaymentId;
import com.v1.paymenthub.modules.payments.domain.model.types.PaymentStatus;

public record PaymentWebhookResponse(
        PaymentId paymentId,
        PaymentStatus status,
        boolean duplicate
) {
}