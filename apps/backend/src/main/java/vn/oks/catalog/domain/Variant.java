package vn.oks.catalog.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.jmolecules.ddd.annotation.Entity;
import org.jmolecules.ddd.annotation.Identity;
import org.jspecify.annotations.Nullable;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.money.Money;
import vn.oks.shared.text.Texts;

/**
 * What a customer orders: a product has one or more. Its id stays the same for as long as it exists, because baskets and
 * quotation requests refer to it.
 *
 * @param name what sets it apart from the other variants; null when it is the only one
 * @param price null when the price is given on request
 * @param priceVisible false keeps the price from the public; it is then on request for them
 * @param sourceId its id in the system it was imported from
 */
@Entity
public record Variant(
        @Identity VariantId id,
        @Nullable String name,
        @Nullable String sku,
        @Nullable Money price,
        boolean priceVisible,
        @Nullable String sourceId) {

    private static final int PRICE_DECIMALS = 2;
    // numeric(18, 2)
    private static final BigDecimal PRICE_LIMIT = BigDecimal.TEN.pow(16);

    public Variant {
        name = Texts.line(name, "The name of a variant", 300, CatalogErrorCode.INVALID_PRODUCT);
        sku = Texts.line(sku, "The code of a variant", 100, CatalogErrorCode.INVALID_PRODUCT);
        price = price == null ? null : checked(price);
    }

    /** With two decimals, as it is stored: amounts that are equal must also be equal as objects. */
    private static Money checked(Money price) {
        BigDecimal amount = price.amount();
        // Zero is how other systems say "on request"; showing it as a price would be wrong.
        if (amount.signum() <= 0 || amount.compareTo(PRICE_LIMIT) >= 0) {
            throw new DomainException(
                    CatalogErrorCode.INVALID_PRODUCT, "A price is above zero, or left out when it is on request.");
        }
        if (amount.stripTrailingZeros().scale() > PRICE_DECIMALS) {
            throw new DomainException(CatalogErrorCode.INVALID_PRODUCT, "A price has two decimals at most.");
        }
        return new Money(amount.setScale(PRICE_DECIMALS, RoundingMode.UNNECESSARY), price.currency());
    }
}
