package vn.oks.shared.paging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.oks.shared.error.PlatformErrorCode;

class PageRequestTests {

    @ParameterizedTest
    @CsvSource({"0, 24", "-1, 24", "1, 0", "1, 101"})
    void rejectsAPageOrSizeOutOfRange(int page, int size) {
        assertThatThrownBy(() -> new PageRequest(page, size))
                .extracting("errorCode")
                .isEqualTo(PlatformErrorCode.INVALID_PAGING);
    }

    @Test
    void acceptsTheBounds() {
        assertThat(new PageRequest(1, 1).size()).isEqualTo(1);
        assertThat(new PageRequest(1, PageRequest.MAX_SIZE).size()).isEqualTo(100);
    }

    @ParameterizedTest
    @CsvSource({"0", "-1", "101"})
    void cursorRequestsHaveTheSameSizeBounds(int size) {
        assertThatThrownBy(() -> new CursorRequest(null, size))
                .extracting("errorCode")
                .isEqualTo(PlatformErrorCode.INVALID_PAGING);
    }

    @ParameterizedTest
    @CsvSource({"0, 0", "1, 1", "24, 1", "25, 2", "48, 2", "49, 3"})
    void totalPagesRoundsUp(long totalItems, int totalPages) {
        assertThat(new Page<>(List.of(), 1, 24, totalItems).totalPages()).isEqualTo(totalPages);
    }

    @Test
    void pagesDoNotChangeWhenTheSourceListDoes() {
        List<String> source = new ArrayList<>(List.of("a"));
        Page<String> page = new Page<>(source, 1, 24, 1);
        CursorPage<String> cursorPage = new CursorPage<>(source, null, false);

        source.add("b");

        assertThat(page.items()).containsExactly("a");
        assertThat(cursorPage.items()).containsExactly("a");
    }
}
