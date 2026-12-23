package vn.oks.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.TestcontainersConfiguration;
import vn.oks.shared.money.Money;
import vn.oks.shared.paging.CursorPage;
import vn.oks.shared.paging.Page;

/**
 * JSON shape of the shared value types, as the application's own mapper writes it (the one Spring MVC uses).
 */
@SpringBootTest
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
class MoneyJsonTests {

    @Autowired
    private JsonMapper json;

    record Priced(@Nullable Money price) {}

    @Test
    void amountIsADecimalStringAndRoundTrips() {
        Money money = new Money(new BigDecimal("1250000"), "VND");

        String written = json.writeValueAsString(money);

        assertThat(written).isEqualTo("{\"amount\":\"1250000\",\"currency\":\"VND\"}");
        assertThat(json.readValue(written, Money.class)).isEqualTo(money);
    }

    @Test
    void amountIsNeverWrittenInScientificNotation() {
        assertThat(json.writeValueAsString(new Money(new BigDecimal("1.25E+6"), "VND")))
                .contains("\"1250000\"");
        assertThat(json.writeValueAsString(new Money(new BigDecimal("1E-7"), "USD")))
                .contains("\"0.0000001\"");
    }

    @Test
    void aMissingPriceStaysNull() {
        assertThat(json.writeValueAsString(new Priced(null))).isEqualTo("{\"price\":null}");
        assertThat(json.readValue("{\"price\":null}", Priced.class).price()).isNull();
    }

    /** A number may already have lost precision in the client, and an exponent can expand to gigabytes of digits. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"1250000\"",
                "{\"currency\":\"VND\"}",
                "{\"amount\":\"1\"}",
                "{\"amount\":null,\"currency\":\"VND\"}",
                "{\"amount\":1250000,\"currency\":\"VND\"}",
                "{\"amount\":\"1E+999999999\",\"currency\":\"VND\"}",
                "{\"amount\":\"-1\",\"currency\":\"VND\"}",
                "{\"amount\":\"abc\",\"currency\":\"VND\"}",
                "{\"amount\":\"12345678901234567890123456789012345678901\",\"currency\":\"VND\"}",
                "{\"amount\":\"1\",\"currency\":\"vnd\"}"
            })
    void rejectsAnythingButADecimalStringAndACurrencyCode(String body) {
        assertThatThrownBy(() -> json.readValue(body, Money.class)).isInstanceOf(JacksonException.class);
    }

    @Test
    void pagesCarryTheNumberOfPages() {
        String written = json.writeValueAsString(new Page<>(List.of("a"), 1, 24, 49));

        assertThat(json.readTree(written))
                .isEqualTo(
                        json.readTree("{\"items\":[\"a\"],\"page\":1,\"size\":24,\"totalItems\":49,\"totalPages\":3}"));
    }

    @Test
    void cursorPagesCarryTheNextCursor() {
        String written = json.writeValueAsString(new CursorPage<>(List.of("a"), null, false));

        assertThat(json.readTree(written))
                .isEqualTo(json.readTree("{\"items\":[\"a\"],\"nextCursor\":null,\"hasMore\":false}"));
    }
}
