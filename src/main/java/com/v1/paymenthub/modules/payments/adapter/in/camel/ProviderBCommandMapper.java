package com.v1.paymenthub.modules.payments.adapter.in.camel;

import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentCommand;
import java.math.BigDecimal;

/**
 * ACL Mapper: converts Provider B payload to internal ReceivePaymentCommand.
 * Prevents external provider format from leaking into core.
 */
public class ProviderBCommandMapper {

    public ReceivePaymentCommand toCommand(ProviderBPayload payload) {
        return new ReceivePaymentCommand(
                payload.provider(),
                payload.externalId(),
                payload.amount(),
                payload.currency()
        );
    }
}