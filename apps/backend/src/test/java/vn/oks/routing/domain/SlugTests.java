package vn.oks.routing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.shared.error.DomainException;

class SlugTests {

    private static final Path INVENTORY = Path.of("../../docs/baseline/url-inventory.csv");

    // One address of the current site ends with a hyphen, so that has to stay possible.
    @ParameterizedTest
    @ValueSource(strings = {"a", "7", "passbox", "plc-s7-200", "may-moc-xay-", "products-2", "api-gateway"})
    void acceptsWhatCanBeAnAddress(String slug) {
        assertThat(new Slug(slug).value()).isEqualTo(slug);
        assertThat(Slug.isWellFormed(slug)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                " ",
                "Passbox",
                "pass_box",
                "-passbox",
                "pass box",
                "bơm",
                "a/b",
                "a.b",
                "a%20b",
                "passbox\n",
                "sitemap.xml"
            })
    void rejectsWhatCannot(String slug) {
        assertInvalid(slug);
        assertThat(Slug.isWellFormed(slug)).isFalse();
    }

    @Test
    void acceptsUpTo200Characters() {
        assertThat(new Slug("a".repeat(200)).value()).hasSize(200);
        assertInvalid("a".repeat(201));
    }

    /** They are, or were on the former site, addresses of something else. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "admin",
                "api",
                "internal",
                "collections",
                "blogs",
                "cart",
                "account",
                "search",
                "products",
                "saved",
                "news",
                "services",
                "catalogue",
                "about",
                "supplier"
            })
    void rejectsReservedNames(String slug) {
        assertInvalid(slug);
    }

    /** Every address of the current site must survive the move (docs/baseline). */
    @Test
    void acceptsEverySlugOfTheCurrentSite() throws IOException {
        List<String> slugs = Files.readAllLines(INVENTORY).stream()
                .skip(1)
                // The first two columns, url and slug, never hold a comma or a line break; a value further on might.
                .filter(line -> line.startsWith("https://"))
                .map(line -> line.split(",", 3)[1])
                .filter(slug -> !slug.isEmpty())
                .toList();

        assertThat(slugs)
                .hasSize(1187)
                .allSatisfy(slug -> assertThat(new Slug(slug).value()).isEqualTo(slug));
    }

    private static void assertInvalid(String slug) {
        assertThatThrownBy(() -> new Slug(slug))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        refused -> assertThat(refused.errorCode()).isEqualTo(RoutingErrorCode.INVALID_SLUG));
    }
}
