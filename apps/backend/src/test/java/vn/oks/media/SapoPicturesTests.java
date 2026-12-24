package vn.oks.media;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SapoPicturesTests {

    @Test
    void theOriginalIsTriedBeforeTheSizeSapoHasMade() {
        String thumbnail = "https://bizweb.dktcdn.net/thumb/grande/100/179/443/products/a.jpg?v=1";

        assertThat(SapoPictures.candidates(thumbnail))
                .containsExactly("https://bizweb.dktcdn.net/100/179/443/products/a.jpg?v=1", thumbnail);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://bizweb.dktcdn.net/100/179/443/products/a.jpg?v=1",
                "https://bizweb.dktcdn.net/100/thumb/grande/a.jpg",
                "https://bizweb.dktcdn.net/thumb/a.jpg",
                "https://bizweb.dktcdn.net/thumb/grande/",
                "https://bizweb.dktcdn.net/a.jpg?from=/thumb/grande/b.jpg",
                "https://pictures.example/thumb/grande/a.jpg",
                "https://bizweb.dktcdn.net.pictures.example/thumb/grande/a.jpg",
                "not an address"
            })
    void anyOtherAddressIsTriedAsItIs(String address) {
        assertThat(SapoPictures.candidates(address)).containsExactly(address);
    }

    @ParameterizedTest
    @CsvSource({
        "http://bizweb.dktcdn.net/a.jpg?v=1, https://bizweb.dktcdn.net/a.jpg?v=1",
        "HTTP://BIZWEB.dktcdn.net/a.jpg, https://BIZWEB.dktcdn.net/a.jpg",
        "'  http://bizweb.dktcdn.net/a.jpg', https://bizweb.dktcdn.net/a.jpg",
        "https://bizweb.dktcdn.net/a.jpg, https://bizweb.dktcdn.net/a.jpg",
        "http://pictures.example/a.jpg, http://pictures.example/a.jpg",
        "http://bizweb.dktcdn.net.pictures.example/a.jpg, http://bizweb.dktcdn.net.pictures.example/a.jpg"
    })
    void onlyThePicturesOfSapoAreMovedToHttps(String given, String expected) {
        assertThat(SapoPictures.overHttps(given)).isEqualTo(expected);
    }
}
