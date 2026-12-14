package com.v1.paymenthub.modules.payments.adapter.in.camel;

import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentUseCase;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.dataformat.JsonLibrary;
import org.springframework.stereotype.Component;

@Component
public class ProviderBInboundRoute extends RouteBuilder {

    private final ReceivePaymentUseCase useCase;
    private final ProviderBCommandMapper mapper;

    public ProviderBInboundRoute(ReceivePaymentUseCase useCase, ProviderBCommandMapper mapper) {
        this.useCase = useCase;
        this.mapper = mapper;
    }

    @Override
    public void configure() {
        from("spring-rabbitmq:payment.in.provider-b")
                .routeId("provider-b-inbound")
                .log("Received message from provider-b: ${body}")
                .unmarshal().json(JsonLibrary.Jackson, ProviderBPayload.class)
                .process(exchange -> {
                    ProviderBPayload payload = exchange.getIn().getBody(ProviderBPayload.class);
                    ReceivePaymentCommand command = mapper.toCommand(payload);
                    exchange.getIn().setBody(command);
                })
                .bean(useCase, "execute")
                .log("Processed payment: ${body}");
    }
}