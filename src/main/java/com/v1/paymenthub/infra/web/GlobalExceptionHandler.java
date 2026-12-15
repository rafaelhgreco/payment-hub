package com.v1.paymenthub.infra.web;

import com.v1.paymenthub.modules.payments.domain.exception.IllegalPaymentTransitionException;
import com.v1.paymenthub.modules.payments.domain.exception.InvalidPaymentException;
import com.v1.paymenthub.sharedkernel.exception.DomainException;
import com.v1.paymenthub.sharedkernel.exception.InvalidMoneyException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler({InvalidMoneyException.class, InvalidPaymentException.class})
    ProblemDetail handleBusinessRule(DomainException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatusCode.valueOf(422), ex.getMessage());
        problem.setTitle("Business rule violated");
        return problem;
    }

    @ExceptionHandler(IllegalPaymentTransitionException.class)
    ProblemDetail handleIllegalTransition(IllegalPaymentTransitionException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Illegal payment transition");
        return problem;
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception ex) {
        log.error("Unexpected error", ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error. Try again later.");
        problem.setTitle("Internal error");
        return problem;
    }
}
