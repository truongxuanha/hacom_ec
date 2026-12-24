package vn.oks.delivery.adapter.out.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SiteAddressTests {

    @ParameterizedTest
    @CsvSource({
        "http://storefront-1:3000, http://storefront-1:3000/plc-s7-200",
        "https://oks.example, https://oks.example/plc-s7-200",
        "HTTPS://oks.example, https://oks.example/plc-s7-200",
        "http://[::1]:3000, http://[::1]:3000/plc-s7-200"
    })
    void aSlugIsAPageBelowTheRoot(String address, String page) {
        assertThat(SiteAddress.parse(address, "p").page("plc-s7-200")).hasToString(page);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "storefront:3000",
                "ftp://storefront",
                "//storefront",
                "http://",
                "http://storefront/",
                "http://storefront/shop",
                "http://storefront?secret-value",
                "http://storefront?",
                "http://storefront#top",
                "http://user:secret-value@storefront",
                "http://storefront:0",
                "http://storefront:65536",
                "http://store front",
                "http://secret-value^"
            })
    void anythingButAnOriginIsRefusedWithoutBeingShown(String address) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> SiteAddress.parse(address, "the.property"))
                .withMessageStartingWith("the.property must be")
                .withMessageNotContaining("secret-value")
                .withMessageNotContaining("front:")
                .withNoCause();
    }

    /** Slugs are checked where they are assigned. This is for the day that something else gets here. */
    @ParameterizedTest
    @CsvSource({
        "../admin, http://shop:3000/..%2Fadmin",
        "a/b, http://shop:3000/a%2Fb",
        "a?b#c, http://shop:3000/a%3Fb%23c",
        "@evil.example, http://shop:3000/@evil.example",
        "//evil.example, http://shop:3000/%2F%2Fevil.example",
        "{x}, http://shop:3000/%7Bx%7D",
        "%2e%2e, http://shop:3000/%252e%252e"
    })
    void nothingInASlugChangesTheHostOrTheStructureOfThePath(String slug, String page) {
        assertThat(SiteAddress.parse("http://shop:3000", "p").page(slug)).hasToString(page);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ".", ".."})
    void aSlugThatStandsForAnotherPathIsRefused(String slug) {
        SiteAddress shop = SiteAddress.parse("http://shop:3000", "p");

        assertThatIllegalArgumentException().isThrownBy(() -> shop.page(slug));
    }

    @Test
    void theRevalidationHasAFixedAddress() {
        assertThat(SiteAddress.parse("http://shop:3000", "p").revalidation())
                .hasToString("http://shop:3000/internal/revalidate");
    }
}
