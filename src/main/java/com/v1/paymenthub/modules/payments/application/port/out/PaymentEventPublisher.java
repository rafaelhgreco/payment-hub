package com.v1.paymenthub.modules.payments.application.port.out;

import com.v1.paymenthub.modules.payments.domain.event.PaymentProcessedEvent;

public interface PaymentEventPublisher {

    void publish(PaymentProcessedEvent event);
}