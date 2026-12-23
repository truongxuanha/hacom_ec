package vn.oks.shared.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTests {

    @Test
    void acceptsZeroAndPositiveAmounts() {
        assertThat(new Money(BigDecimal.ZERO, "VND").amount()).isZero();
        assertThat(new Money(new BigDecimal("1250000.50"), "USD").currency()).isEqualTo("USD");
    }

    @Test
    void rejectsANegativeAmount() {
        assertThatThrownBy(() -> new Money(new BigDecimal("-1"), "VND")).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"vnd", "VN", "VNDD", "V1D", "", " VND"})
    void rejectsACurrencyThatIsNotThreeUppercaseLetters(String currency) {
        assertThatThrownBy(() -> new Money(BigDecimal.ONE, currency)).isInstanceOf(IllegalArgumentException.class);
    }
}
