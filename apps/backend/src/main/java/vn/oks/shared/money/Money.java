package vn.oks.shared.money;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * A non-negative amount in one currency.
 * <p>
 * Equality follows {@link BigDecimal#equals}, so the scale counts: 1.50 and 1.5 are not equal. Compare amounts with
 * {@code compareTo}.
 *
 * @param currency ISO 4217 code, three uppercase letters
 */
public record Money(BigDecimal amount, String currency) {

    private static final Pattern CURRENCY_CODE = Pattern.compile("[A-Z]{3}");

    public Money {
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("amount must not be negative");
        }
        if (!CURRENCY_CODE.matcher(currency).matches()) {
            throw new IllegalArgumentException("currency must be three uppercase letters");
        }
    }
}
