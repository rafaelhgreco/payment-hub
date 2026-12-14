package com.v1.paymenthub.modules.payments.adapter.out.http;

import com.v1.paymenthub.modules.payments.domain.model.Payment;
import com.v1.paymenthub.sharedkernel.model.Money;
import com.v1.paymenthub.sharedkernel.model.PaymentId;
import com.v1.paymenthub.sharedkernel.types.PaymentStatus;

import java.time.Instant;

/**
 * ACL Mapper: converts internal Payment domain to external NotifyMerchantCommand.
 * This prevents leaking domain model outside the module.
 */
public class NotifyMerchantCommandMapper {

    public NotifyMerchantCommand toCommand(Payment payment) {
        return new NotifyMerchantCommand(
                payment.getId(),
                payment.getProvider(),
                payment.getExternalId(),
                payment.getMoney(),
                payment.getStatus().toSharedKernel(),
                payment.getUpdatedAt()
        );
    }
}