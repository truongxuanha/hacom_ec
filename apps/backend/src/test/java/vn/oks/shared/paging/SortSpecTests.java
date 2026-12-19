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

    @ParameterizedTest
    @ValueSource(strings = {"-", "name,", ",name", "name,,price", "name,name", "name,-name", "--name", "NAME"})
    void rejectsMalformedOrRepeatedFields(String raw) {
        assertThatThrownBy(() -> SortSpec.parse(raw, Set.of("name", "price")))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode")
                .isEqualTo(PlatformErrorCode.INVALID_SORT);
    }
}
