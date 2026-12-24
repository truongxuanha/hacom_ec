package vn.oks.media.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class AssetTests {

    private static final ContentHash HASH = new ContentHash("0123456789abcdef".repeat(4));

    @Test
    void hasItsWidthsNarrowestFirst() {
        assertThat(new Asset(HASH, 300, 200, List.of(160, 300), 300).widths()).containsExactly(160, 300);
    }

    @Test
    void nothingElseIsOne() {
        assertRefused(0, 200, List.of(160), 300);
        assertRefused(300, 0, List.of(160), 300);
        assertRefused(300, 200, List.of(), 300);
        assertRefused(300, 200, List.of(0, 160), 300);
        assertRefused(300, 200, List.of(300, 160), 300);
        assertRefused(300, 200, List.of(160, 160), 300);
        assertRefused(300, 200, List.of(160), 0);
    }

    private static void assertRefused(int width, int height, List<Integer> widths, int fallbackWidth) {
        assertThatThrownBy(() -> new Asset(HASH, width, height, widths, fallbackWidth))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
