package vn.oks.shared.paging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.oks.shared.paging.SortOrder.Direction.ASC;
import static vn.oks.shared.paging.SortOrder.Direction.DESC;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

class SortSpecTests {

    @Test
    void parsesFieldsAndDirectionsInOrder() {
        assertThat(SortSpec.parse("-updatedAt,name", Set.of("updatedAt", "name")))
                .containsExactly(new SortOrder("updatedAt", DESC), new SortOrder("name", ASC));
    }

    @Test
    void toleratesSpacesAroundFields() {
        assertThat(SortSpec.parse(" -updatedAt , name ", Set.of("updatedAt", "name")))
                .containsExactly(new SortOrder("updatedAt", DESC), new SortOrder("name", ASC));
    }

    @Test
    void isEmptyWithoutASortParameter() {
        assertThat(SortSpec.parse(null, Set.of("name"))).isEmpty();
        assertThat(SortSpec.parse("  ", Set.of("name"))).isEmpty();
    }

    @Test
    void rejectsAFieldThatIsNotAllowed() {
        assertThatThrownBy(() -> SortSpec.parse("price", Set.of("name")))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(PlatformErrorCode.INVALID_SORT);
    }

    /** The detail goes to the client and into its logs, so it repeats only the start of a long field name. */
    @Test
    void repeatsOnlyTheStartOfALongFieldName() {
        String sent = "x".repeat(10_000);

        assertThatThrownBy(() -> SortSpec.parse(sent, Set.of("name")))
                .hasMessage("Cannot sort by '" + "x".repeat(40) + "...'. Use each of these at most once: name.");
    }

    /** Cutting a surrogate pair in half would leave text that cannot be written as JSON. */
    @Test
    void cutsALongFieldNameBetweenCharacters() {
        String sent = "x".repeat(39) + "\uD83D\uDE00".repeat(3);

        assertThatThrownBy(() -> SortSpec.parse(sent, Set.of("name")))
                .hasMessageContaining("'" + "x".repeat(39) + "\uD83D\uDE00...'");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-", "name,", ",name", "name,,price", "name,name", "name,-name", "--name", "NAME"})
    void rejectsMalformedOrRepeatedFields(String raw) {
        assertThatThrownBy(() -> SortSpec.parse(raw, Set.of("name", "price")))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode")
                .isEqualTo(PlatformErrorCode.INVALID_SORT);
    }
}
