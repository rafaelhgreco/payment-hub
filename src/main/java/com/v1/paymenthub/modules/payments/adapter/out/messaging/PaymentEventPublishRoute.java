package com.v1.paymenthub.modules.payments.adapter.out.messaging;

import com.v1.paymenthub.sharedkernel.model.PaymentProcessedEvent;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.dataformat.JsonLibrary;
import org.springframework.stereotype.Component;

@Component
public class PaymentEventPublishRoute extends RouteBuilder {

    @Override
    public void configure() {
        from("direct:publish-payment-event")
                .routeId("payment-event-publish")
                .marshal().json(JsonLibrary.Jackson)
                .to("spring-rabbitmq:payment.events?exchange=payment.events&routingKey=payment.processed");
    }
}