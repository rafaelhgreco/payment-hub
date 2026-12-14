package com.v1.paymenthub.modules.payments.adapter.out.http;

import com.v1.paymenthub.modules.payments.application.port.out.MerchantNotifier;
import com.v1.paymenthub.modules.payments.domain.model.Payment;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class MerchantNotifierAdapter implements MerchantNotifier {

    private final RestClient restClient;
    private final NotifyMerchantCommandMapper mapper;

    public MerchantNotifierAdapter(RestClient.Builder restClientBuilder, NotifyMerchantCommandMapper mapper) {
        this.restClient = restClientBuilder
                .baseUrl("http://merchant-api.example.com") // Configure via properties
                .build();
        this.mapper = mapper;
    }

    @Override
    public void notify(NotifyMerchantCommand command) {
        // ACL: domain already mapped to external command
        restClient.post()
                .uri("/api/merchants/notify")
                .body(command)
                .retrieve()
                .toBodilessEntity();
    }
}