package com.v1.paymenthub.modules.payments.adapter.in.web;

import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentResult;
import com.v1.paymenthub.sharedkernel.model.Money;
import com.v1.paymenthub.sharedkernel.model.PaymentId;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.factory.Mappers;

@Mapper
public interface PaymentWebhookMapper {

    PaymentWebhookMapper INSTANCE = Mappers.getMapper(PaymentWebhookMapper.class);

    @Mapping(target = "provider", source = "provider")
    @Mapping(target = "externalId", source = "request.externalId")
    @Mapping(target = "amount", source = "request.amount")
    @Mapping(target = "currency", source = "request.currency")
    ReceivePaymentCommand toCommand(String provider, PaymentWebhookRequest request);

    @Mapping(target = "paymentId", source = "result.paymentId")
    @Mapping(target = "status", source = "result.status")
    @Mapping(target = "duplicate", source = "result.duplicate")
    PaymentWebhookResponse toResponse(ReceivePaymentResult result);
}