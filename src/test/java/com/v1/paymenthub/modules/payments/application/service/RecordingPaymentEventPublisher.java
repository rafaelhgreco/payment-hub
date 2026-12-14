package com.v1.paymenthub.modules.payments.application.service;

import com.v1.paymenthub.modules.payments.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.modules.payments.domain.event.PaymentProcessedEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@Profile("test")
public class RecordingPaymentEventPublisher implements PaymentEventPublisher {

    private final List<PaymentProcessedEvent> publishedEvents = new ArrayList<>();

    @Override
    public void publish(PaymentProcessedEvent event) {
        publishedEvents.add(event);
    }

    public List<PaymentProcessedEvent> publishedEvents() {
        return List.copyOf(publishedEvents);
    }

    public void clear() {
        publishedEvents.clear();
    }
}