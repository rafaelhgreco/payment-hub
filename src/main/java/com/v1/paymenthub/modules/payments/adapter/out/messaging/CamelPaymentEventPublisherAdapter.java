package com.v1.paymenthub.modules.payments.adapter.out.messaging;

import com.v1.paymenthub.modules.payments.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.modules.payments.domain.event.PaymentProcessedEvent;
import org.apache.camel.ProducerTemplate;
import org.springframework.stereotype.Component;

@Component
public class CamelPaymentEventPublisherAdapter implements PaymentEventPublisher {

    private final ProducerTemplate producerTemplate;

    public CamelPaymentEventPublisherAdapter(ProducerTemplate producerTemplate) {
        this.producerTemplate = producerTemplate;
    }

    @Override
    public void publish(PaymentProcessedEvent event) {
        com.v1.paymenthub.sharedkernel.model.PaymentProcessedEvent sharedEvent = event.toSharedKernel();
        producerTemplate.sendBody("spring-rabbitmq:payment.events", sharedEvent);
    }
}