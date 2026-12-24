package vn.oks.catalog.adapter.out.html;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.catalog.application.port.out.DescriptionPictures;
import vn.oks.media.Picture;
import vn.oks.media.Picture.Variant;

class JsoupDescriptionPicturesTests {

    private static final String URL = "https://cdn.oks.vn/a.jpg";
    private static final Picture READY = new Picture(
            300,
            200,
            List.of(new Variant(160, "https://p.example/160.avif"), new Variant(300, "https://p.example/300.avif")),
            "https://p.example/300.jpg");
    private static final String SOURCE =
            "<source type=\"image/avif\" srcset=\"https://p.example/160.avif 160w, https://p.example/300.avif 300w\">";

    private final DescriptionPictures pictures = new JsoupDescriptionPictures();

    @Test
    void aPictureThatIsReadyComesInItsSizes() {
        assertThat(pictures.withPictures(
                        "<p>Trước <img src=\"" + URL + "\" alt=\"Van &quot;A&quot; &amp; B\"> sau</p>",
                        Map.of(URL, READY)))
                .isEqualTo("<p>Trước <picture>" + SOURCE
                        + "<img src=\"https://p.example/300.jpg\" alt=\"Van &quot;A&quot; &amp; B\" width=\"300\""
                        + " height=\"200\"></picture> sau</p>");
    }

    /** The look of the page stays the same: it is shown as wide as the editor wants it. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "width=\"150\"                 | width=\"150\" height=\"100\"",
                "width=\"600\" height=\"600\"  | width=\"600\" height=\"400\"",
                "width=\"1\"                   | width=\"1\" height=\"1\"",
                "height=\"50\"                 | height=\"200\" width=\"300\"",
            })
    void aWidthInTheDescriptionStaysWithTheProportionsOfThePicture(String size, String expected) {
        assertThat(pictures.withPictures("<img src=\"" + URL + "\" " + size + ">", Map.of(URL, READY)))
                .isEqualTo("<picture>" + SOURCE + "<img src=\"https://p.example/300.jpg\" " + expected + "></picture>");
    }

    @Test
    void theAddressIsTheTextTheHtmlStandsFor() {
        String html = "<img src=\"https://cdn.oks.vn/a.jpg?x=1&amp;y=2\">";
        String address = "https://cdn.oks.vn/a.jpg?x=1&y=2";

        assertThat(pictures.addressesIn(html)).containsExactly(address);
        assertThat(pictures.withPictures(html, Map.of(address, READY))).startsWith("<picture>");
    }

    /** What jsoup itself would write in another way included. */
    @Test
    void everythingElseStaysCharacterByCharacter() {
        String before =
                "\n <p>Áp suất &lt; 5 &#38; &nbsp;\u00a0 > 3 🔧<br/>\r\n<IMG alt='x' src='https://cdn.oks.vn/b.jpg'>";
        String between = "<table><tbody><tr><td>1</td>\t<td><a href=\"https://oks.com.vn/?a=1&b=2\">";
        String after = "</a></td></tr></tbody></table>  ";

        assertThat(pictures.withPictures(before + image(URL) + between + image(URL) + after, Map.of(URL, READY)))
                .isEqualTo(before + shown() + between + shown() + after);
    }

    /** More than the parser has in its buffer. */
    @Test
    void picturesAreFoundInALongText() {
        String text = "<p>" + "Đèn 🔧 &amp; ".repeat(10_000) + "</p>\n";

        assertThat(pictures.withPictures(text + image(URL) + text + image(URL), Map.of(URL, READY)))
                .isEqualTo(text + shown() + text + shown());
    }

    @ParameterizedTest
    @ValueSource(strings = {"<p>Không có ảnh &amp; gì</p>", "<p><img src='https://cdn.oks.vn/b.jpg' alt=x /></p>", ""})
    void withoutAPictureThatIsReadyItIsTheSameText(String html) {
        assertThat(pictures.withPictures(html, Map.of(URL, READY))).isEqualTo(html);
    }

    @Test
    void noDescriptionHasNoPictures() {
        assertThat(pictures.withPictures(null, Map.of(URL, READY))).isNull();
        assertThat(pictures.addressesIn(null)).isEmpty();
    }

    @Test
    void eachAddressIsNamedOnce() {
        assertThat(pictures.addressesIn(image(URL) + image("https://cdn.oks.vn/b.jpg") + image(URL)))
                .containsExactlyInAnyOrder(URL, "https://cdn.oks.vn/b.jpg");
    }

    /** What the sanitizer lets through is what is compared: an address with spaces or quotes in it as well. */
    @Test
    void whatIsNamedIsFoundAgain() {
        String html = new JsoupHtmlSanitizer()
                .sanitize(
                        "<img src=\"https://cdn.oks.vn/a b&quot;ă'&lt;.jpg \"><p><img src='https://cdn.oks.vn/%20'></p>");
        List<String> addresses = List.copyOf(pictures.addressesIn(html));

        assertThat(addresses).hasSize(2);
        for (String address : addresses) {
            String shown = Objects.requireNonNull(pictures.withPictures(html, Map.of(address, READY)));
            assertThat(Jsoup.parse(shown).select("picture")).hasSize(1);
        }
    }

    private static String image(String url) {
        return "<img src=\"" + url + "\">";
    }

    private static String shown() {
        return "<picture>" + SOURCE + "<img src=\"https://p.example/300.jpg\" width=\"300\" height=\"200\"></picture>";
    }
}
