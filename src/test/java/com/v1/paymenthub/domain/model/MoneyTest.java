package com.v1.paymenthub.domain.model;

import com.v1.paymenthub.domain.exception.InvalidMoneyException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class MoneyTest {
    @Test
    void shouldNormalizeScaleToTheCurrencyFractionDigits() {
        Money money = Money.of(new BigDecimal("10"), "BRL");
        assertThat(money.amount()).isEqualByComparingTo("10.00");
        assertThat(money.amount().scale()).isEqualTo(2);
    }

    @Test
    void shouldRejectMoreDecimalPlacesThanTheCurrencyAllows() {
        assertThatThrownBy(() -> Money.of(new BigDecimal("10.005"), "BRL")).isInstanceOf(InvalidMoneyException.class);
    }

    @Test
    void shouldCompareAmountsInTheSameCurrency() {
        Money small = Money.of(new BigDecimal("10.00"), "BRL");
        Money big = Money.of(new BigDecimal("10.01"), "BRL");
        assertThat(big.isGreaterThan(small)).isTrue();
        assertThat(small.isGreaterThan(big)).isFalse();
        assertThat(small.isGreaterThan(small)).isFalse();
    }
}
