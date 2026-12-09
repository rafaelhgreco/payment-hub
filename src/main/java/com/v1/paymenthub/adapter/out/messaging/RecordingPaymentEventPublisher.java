package com.v1.paymenthub.adapter.out.messaging;

import com.v1.paymenthub.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.domain.event.PaymentProcessedEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Collections;

public class RecordingPaymentEventPublisher implements PaymentEventPublisher {

    private final List<PaymentProcessedEvent> events = new ArrayList<>();

    @Override
    public void publish(PaymentProcessedEvent event) {
        events.add(event);
    }

    public List<PaymentProcessedEvent> events() {
        return Collections.unmodifiableList(events);
    }
}
