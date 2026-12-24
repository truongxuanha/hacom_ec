package vn.oks.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.money.Money;

/** The parts of a product: addresses, specifications, documents, pictures and variants. */
class ProductValuesTests {

    private static final HttpsUrl URL = new HttpsUrl("https://cdn.oks.vn/a.jpg");

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://bizweb.dktcdn.net/100/179/443/products/plc-s7-200-jpeg.jpg?v=1487396000000",
                "https://oks.vn/tai-lieu/B%C6%A1m.pdf"
            })
    void acceptsHttpsAddresses(String url) {
        assertThat(new HttpsUrl(url).value()).isEqualTo(url);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "http://oks.vn/a.jpg",
                "HTTPS://oks.vn/a.jpg",
                "//oks.vn/a.jpg",
                "/a.jpg",
                "javascript:alert(1)",
                "data:image/png;base64,AAAA",
                "https:///a.jpg",
                "https://",
                "https://oks.vn@evil.example/a.jpg",
                "https://oks.vn/a b.jpg",
                "https://oks.vn/\"onerror=alert(1)",
                " https://oks.vn/a.jpg"
            })
    void rejectsEveryOtherAddress(String url) {
        assertInvalid(() -> new HttpsUrl(url));
    }

    @Test
    void anAddressHasALengthLimit() {
        String prefix = "https://oks.vn/";

        assertThat(new HttpsUrl(prefix + "a".repeat(2000 - prefix.length())).value())
                .hasSize(2000);
        assertInvalid(() -> new HttpsUrl(prefix + "a".repeat(2001 - prefix.length())));
    }

    @Test
    void aSpecificationHasALabelAndAValue() {
        assertThat(new Specification(" Điện áp ", " 220 V ")).isEqualTo(new Specification("Điện áp", "220 V"));
        assertInvalid(() -> new Specification(" ", "220 V"));
        assertInvalid(() -> new Specification("Điện áp", ""));
        assertInvalid(() -> new Specification("Điện\náp", "220 V"));
    }

    @Test
    void aDocumentHasAName() {
        assertThat(new Document(" Catalogue ", URL).name()).isEqualTo("Catalogue");
        assertInvalid(() -> new Document("  ", URL));
    }

    @ParameterizedTest
    @CsvSource({"800,", ",600", "0,600", "800,0", "-1,-1"})
    void aPictureHasBothSizesOrNeither(@Nullable Integer width, @Nullable Integer height) {
        assertInvalid(() -> new MediaItem(URL, null, width, height));
    }

    @Test
    void aPictureMayLackSizeAndDescription() {
        assertThat(new MediaItem(URL, " ", null, null)).isEqualTo(new MediaItem(URL, null, null, null));
        assertThat(new MediaItem(URL, "PLC", 800, 600).width()).isEqualTo(800);
    }

    @Test
    void aVariantMayLackEverythingButItsId() {
        VariantId id = VariantId.newId();

        assertThat(new Variant(id, " ", "", null, true, null)).isEqualTo(new Variant(id, null, null, null, true, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "0.001", "10.005", "10000000000000000"})
    void rejectsWhatIsNoPrice(String amount) {
        assertInvalid(() -> priced(amount));
    }

    /** Otherwise a product read from the database would differ from the same one in a request. */
    @Test
    void equalPricesAreEqualHoweverTheyAreWritten() {
        VariantId id = VariantId.newId();
        Money plain = new Money(new BigDecimal("1250000"), "VND");
        Money exponent = new Money(new BigDecimal("1.25E+6"), "VND");
        Money decimals = new Money(new BigDecimal("1250000.000"), "VND");

        Variant variant = new Variant(id, null, null, plain, true, null);

        assertThat(variant).isEqualTo(new Variant(id, null, null, exponent, true, null));
        assertThat(variant).isEqualTo(new Variant(id, null, null, decimals, true, null));
        assertThat(priced("9999999999999999.99").price()).isNotNull();
    }

    private static Variant priced(String amount) {
        return new Variant(VariantId.newId(), null, null, new Money(new BigDecimal(amount), "VND"), true, null);
    }

    private static void assertInvalid(ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(
                        DomainException.class,
                        refused -> assertThat(refused.errorCode()).isEqualTo(CatalogErrorCode.INVALID_PRODUCT));
    }
}
