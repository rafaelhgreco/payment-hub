package com.v1.paymenthub.modules.payments.application.service;

import com.v1.paymenthub.modules.payments.adapter.out.http.NotifyMerchantCommand;
import com.v1.paymenthub.modules.payments.application.port.out.MerchantNotifier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@Profile("test")
public class RecordingMerchantNotifier implements MerchantNotifier {

    private final List<NotifyMerchantCommand> notifiedCommands = new ArrayList<>();

    @Override
    public void notify(NotifyMerchantCommand command) {
        notifiedCommands.add(command);
    }

    public List<NotifyMerchantCommand> notifiedCommands() {
        return List.copyOf(notifiedCommands);
    }

    public void clear() {
        notifiedCommands.clear();
    }
}