package com.v1.paymenthub.modules.payments.adapter.in.camel;

import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentUseCase;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.dataformat.JsonLibrary;
import org.springframework.stereotype.Component;

@Component
public class ProviderAInboundRoute extends RouteBuilder {

    private final ReceivePaymentUseCase useCase;
    private final ProviderACommandMapper mapper;

    public ProviderAInboundRoute(ReceivePaymentUseCase useCase, ProviderACommandMapper mapper) {
        this.useCase = useCase;
        this.mapper = mapper;
    }

    @Override
    public void configure() {
        from("spring-rabbitmq:payment.in.provider-a")
                .routeId("provider-a-inbound")
                .log("Received message from provider-a: ${body}")
                .unmarshal().json(JsonLibrary.Jackson, ProviderAPayload.class)
                .process(exchange -> {
                    ProviderAPayload payload = exchange.getIn().getBody(ProviderAPayload.class);
                    ReceivePaymentCommand command = mapper.toCommand(payload);
                    exchange.getIn().setBody(command);
                })
                .bean(useCase, "execute")
                .log("Processed payment: ${body}");
    }
}