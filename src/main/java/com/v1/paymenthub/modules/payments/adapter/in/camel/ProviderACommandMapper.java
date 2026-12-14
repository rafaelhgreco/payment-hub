package com.v1.paymenthub.modules.payments.adapter.in.camel;

import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentCommand;
import java.math.BigDecimal;

/**
 * ACL Mapper: converts Provider A payload to internal ReceivePaymentCommand.
 * Prevents external provider format from leaking into core.
 */
public class ProviderACommandMapper {

    public ReceivePaymentCommand toCommand(ProviderAPayload payload) {
        return new ReceivePaymentCommand(
                payload.provider(),
                payload.externalId(),
                payload.amount(),
                payload.currency()
        );
    }
}