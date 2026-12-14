package com.v1.paymenthub.modules.payments.application.port.out;

import com.v1.paymenthub.modules.payments.adapter.out.http.NotifyMerchantCommand;

public interface MerchantNotifier {

    void notify(NotifyMerchantCommand command);
}