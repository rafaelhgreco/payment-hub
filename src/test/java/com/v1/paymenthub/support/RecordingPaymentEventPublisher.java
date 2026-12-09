package com.v1.paymenthub.support;

import com.v1.paymenthub.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.domain.event.PaymentProcessedEvent;

import java.util.ArrayList;
import java.util.List;

public class RecordingPaymentEventPublisher implements PaymentEventPublisher {

    private final List<PaymentProcessedEvent> events = new ArrayList<>();

    @Override
    public void publish(PaymentProcessedEvent event) {
        events.add(event);
    }

    public List<PaymentProcessedEvent> events() {
        return List.copyOf(events);
    }
}
