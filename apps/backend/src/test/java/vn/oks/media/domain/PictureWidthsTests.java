package vn.oks.media.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PictureWidthsTests {

    @ParameterizedTest
    @CsvSource({
        "100, 100",
        "160, 160",
        "300, 160 300",
        "1000, 160 320 480 640 960 1000",
        "1280, 160 320 480 640 960 1280",
        "4000, 160 320 480 640 960 1280"
    })
    void aPictureIsMadeSmallerAndNeverLarger(int original, String widths) {
        assertThat(PictureWidths.of(original))
                .containsExactlyElementsOf(
                        Arrays.stream(widths.split(" ")).map(Integer::valueOf).toList());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void nothingHasNoWidths(int original) {
        assertThatThrownBy(() -> PictureWidths.of(original)).isInstanceOf(IllegalArgumentException.class);
    }
}
