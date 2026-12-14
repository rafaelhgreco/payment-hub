package com.v1.paymenthub.infra.config;

import com.v1.paymenthub.modules.merchants.MerchantsConfig;
import com.v1.paymenthub.modules.payments.PaymentsConfig;
import com.v1.paymenthub.modules.providers.ProvidersConfig;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Global application configuration.
 * Imports module configurations and scans infra packages.
 */
@Configuration
@Import({ PaymentsConfig.class, MerchantsConfig.class, ProvidersConfig.class })
public class PaymentHubConfig {
    // Cross-cutting configuration (security, metrics, openapi) goes here
}