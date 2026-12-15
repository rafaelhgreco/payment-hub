package com.v1.paymenthub.modules.payments.adapter.in.web;

import com.v1.paymenthub.infra.web.GlobalExceptionHandler;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentResult;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.modules.payments.domain.model.types.PaymentStatus;
import com.v1.paymenthub.sharedkernel.exception.InvalidMoneyException;
import com.v1.paymenthub.sharedkernel.model.PaymentId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentWebhookControllerTest {

    private ReceivePaymentUseCase useCase;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        useCase = Mockito.mock(ReceivePaymentUseCase.class);
        PaymentWebhookController controller = new PaymentWebhookController(
                useCase, PaymentWebhookMapper.INSTANCE);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void returns201WhenPaymentIsNew() throws Exception {
        when(useCase.execute(any())).thenReturn(
                new ReceivePaymentResult(PaymentId.newId(), PaymentStatus.CONFIRMED, false));

        mockMvc.perform(post("/webhooks/payments/stripe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalId\":\"evt_1\",\"amount\":\"100.00\",\"currency\":\"BRL\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.duplicate").value(false));
    }

    @Test
    void returns200WhenPaymentIsDuplicate() throws Exception {
        when(useCase.execute(any())).thenReturn(
                new ReceivePaymentResult(PaymentId.newId(), PaymentStatus.CONFIRMED, true));

        mockMvc.perform(post("/webhooks/payments/stripe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalId\":\"evt_1\",\"amount\":\"100.00\",\"currency\":\"BRL\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.duplicate").value(true));
    }

    @Test
    void returns400ProblemDetailWhenBodyIsMalformed() throws Exception {
        mockMvc.perform(post("/webhooks/payments/stripe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void returns422ProblemDetailWhenBusinessRuleIsViolated() throws Exception {
        when(useCase.execute(any())).thenThrow(new InvalidMoneyException("Unknown currency code: XXX1"));

        mockMvc.perform(post("/webhooks/payments/stripe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalId\":\"evt_1\",\"amount\":\"100.00\",\"currency\":\"XXX1\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.detail").value("Unknown currency code: XXX1"));
    }
}
