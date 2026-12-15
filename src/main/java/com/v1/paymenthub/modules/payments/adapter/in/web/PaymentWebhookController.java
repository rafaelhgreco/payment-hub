package com.v1.paymenthub.modules.payments.adapter.in.web;

import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentResult;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentUseCase;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/webhooks/payments")
public class PaymentWebhookController {

    private final ReceivePaymentUseCase useCase;
    private final PaymentWebhookMapper mapper;

    public PaymentWebhookController(ReceivePaymentUseCase useCase, PaymentWebhookMapper mapper) {
        this.useCase = useCase;
        this.mapper = mapper;
    }

    @PostMapping("/{provider}")
    public ResponseEntity<PaymentWebhookResponse> receive(
            @PathVariable String provider,
            @Valid @RequestBody PaymentWebhookRequest request) {
        
        ReceivePaymentCommand command = mapper.toCommand(provider, request);
        ReceivePaymentResult result = useCase.execute(command);

        HttpStatus status = result.duplicate() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(mapper.toResponse(result));
    }
}