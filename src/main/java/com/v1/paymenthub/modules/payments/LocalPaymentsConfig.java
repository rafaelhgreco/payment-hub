package com.v1.paymenthub.modules.payments;

import com.v1.paymenthub.modules.payments.application.port.out.MerchantNotifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("local")
public class LocalPaymentsConfig {

    @Bean
    @Primary
    MerchantNotifier mockMerchantNotifier() {
        return notification -> {
            // No-op para ambiente local
        };
    }
}