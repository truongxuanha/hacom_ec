package vn.oks.catalog.adapter.out.html;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeVisitor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import vn.oks.catalog.application.port.out.HtmlSanitizer.Imported;
import vn.oks.catalog.domain.CatalogErrorCode;
import vn.oks.shared.error.DomainException;

/** What the sanitiser lets through goes into the public page as it is. */
class JsoupHtmlSanitizerTests {

    private static final Set<String> CELL = Set.of("colspan", "rowspan");

    /** Everything that may be in the result, written down again here: a longer list in the code must fail. */
    private static final Map<String, Set<String>> ALLOWED = Map.ofEntries(
            Map.entry("p", Set.of()),
            Map.entry("h2", Set.of()),
            Map.entry("h3", Set.of()),
            Map.entry("h4", Set.of()),
            Map.entry("ul", Set.of()),
            Map.entry("ol", Set.of()),
            Map.entry("li", Set.of()),
            Map.entry("table", Set.of()),
            Map.entry("caption", Set.of()),
            Map.entry("thead", Set.of()),
            Map.entry("tbody", Set.of()),
            Map.entry("tfoot", Set.of()),
            Map.entry("tr", Set.of()),
            Map.entry("th", CELL),
            Map.entry("td", CELL),
            Map.entry("strong", Set.of()),
            Map.entry("em", Set.of()),
            Map.entry("sub", Set.of()),
            Map.entry("sup", Set.of()),
            Map.entry("br", Set.of()),
            Map.entry("a", Set.of("href", "rel")),
            Map.entry("img", Set.of("src", "alt", "width", "height")));

    /** Far from the 512 of the parser, and of browsers. */
    private static final int DEEPEST = 80;

    private final JsoupHtmlSanitizer sanitizer = new JsoupHtmlSanitizer();

    @Test
    void aTableFromWordKeepsItsTextAndLosesTheRest() {
        String clean = clean(resource("description-from-word.html"));

        assertThat(withoutSpaces(clean)).isEqualTo(withoutSpaces("""
                        <p>&nbsp;</p>
                        <table><tbody><tr>
                          <td><p><strong>Tên sản phẩm:</strong></p></td>
                          <td><p>:</p></td>
                          <td><p>Đèn chiếu sáng khẩn cấp – Emergency &nbsp;Lamp</p></td>
                        </tr></tbody></table>
                        """));
    }

    /** The cells of this one call a function of a site that is gone. */
    @Test
    void aTableWithScriptLinksKeepsTheTextOfTheLinks() {
        String clean = clean(resource("description-with-script-links.html"));

        assertThat(clean).contains("TH-5820-B", "3/4\"").doesNotContain("<a", "javascript", "Pulse_Valve");
        assertAllowed(clean);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "<p>Mô tả <strong>đậm</strong> và <em>nghiêng</em><br>dòng hai</p>",
                "<h2>Một</h2><h3>Hai</h3><h4>Ba</h4>",
                "<ul><li>Một</li><li>Hai<ol><li>Ba</li></ol></li></ul>",
                "<table><caption>Bảng</caption><thead><tr><th colspan=\"2\">A</th></tr></thead>"
                        + "<tbody><tr><td rowspan=\"3\">1</td><td>2</td></tr></tbody>"
                        + "<tfoot><tr><td>3</td></tr></tfoot></table>",
                "<p><a href=\"tel:+84901234567\">Gọi</a> <a href=\"mailto:oks@oks.com.vn\">Viết</a></p>",
                "<p><img src=\"https://cdn.oks.vn/a.jpg?v=1&amp;w=2\" alt=\"Mặt trước\" width=\"700\" height=\"370\"></p>",
                "<p>1 &lt; 2 &amp; 3 &gt; 2</p>",
                "<p>CO<sub>2</sub>, 5 m<sup>2</sup>, 10<sup>-3</sup></p>",
                "Không có thẻ nào"
            })
    void whatIsAllowedStaysAsItIs(String html) {
        assertThat(clean(html)).isEqualTo(html);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "<h1>Tiêu đề</h1> | <h2>Tiêu đề</h2>",
                "<h5>Năm</h5><h6>Sáu</h6> | <h4>Năm</h4><h4>Sáu</h4>",
                "<p><b>đậm</b><i>nghiêng</i></p> | <p><strong>đậm</strong><em>nghiêng</em></p>",
                // Unwrapped, the two lines would run together.
                "<div>Một</div><div>Hai</div> | <p>Một</p><p>Hai</p>",
                "<div><p>Một</p><p>Hai</p></div> | <p>Một</p><p>Hai</p>",
                "<p class=\"x\" style=\"color:red\" id=\"y\" data-z=\"1\">Chữ</p> | <p>Chữ</p>",
                "<p><span lang=\"EN\">Chữ<o:p></o:p></span><font color=\"red\">đỏ</font></p> | <p>Chữđỏ</p>",
                "<p>Trước<!-- ghi chú -->sau</p> | <p>Trướcsau</p>",
                "<p>m<sup class=\"x\" style=\"top:0\">2</sup></p> | <p>m<sup>2</sup></p>",
                "<td colspan=\"2\">x</td> | x",
                "<p>Chưa đóng <strong>thẻ | <p>Chưa đóng <strong>thẻ</strong></p>"
            })
    void theRestIsReplacedOrDropped(String html, String expected) {
        assertThat(clean(html)).isEqualTo(expected);
    }

    /** Whatever starts on a line of its own in a browser must not run into its neighbour once its element is gone. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "<center>A</center><center>B</center> | <p>A</p><p>B</p>",
                "<blockquote>Một</blockquote><blockquote>Hai</blockquote> | <p>Một</p><p>Hai</p>",
                "<section>Một</section><article>Hai</article> | <p>Một</p><p>Hai</p>",
                "<address>Một</address><aside>Hai</aside> | <p>Một</p><p>Hai</p>",
                "<dl><dt>A</dt><dd>B</dd></dl> | <p>A</p><p>B</p>",
                "<form>Một<fieldset><legend>Hai</legend>Ba</fieldset></form> | <p>Một</p><p>Hai</p><p>Ba</p>",
                "<details><summary>Một</summary>Hai</details> | <p>Một</p><p>Hai</p>",
                "<menu><li>Một</li><li>Hai</li></menu> | <ul><li>Một</li><li>Hai</li></ul>",
                "<figure><img src=\"https://cdn.oks.vn/a.jpg\"><figcaption>Ảnh</figcaption></figure>"
                        + " | <p><img src=\"https://cdn.oks.vn/a.jpg\"></p><p>Ảnh</p>",
                // Text next to blocks becomes a paragraph, together with what is in the same line.
                "<div>Một</div>chữ<div>Hai<table><tbody><tr><td>1</td></tr></tbody></table></div>"
                        + " | <p>Một</p><p>chữ</p><p>Hai</p><table><tbody><tr><td>1</td></tr></tbody></table>",
                "<div>Một <b>hai</b><span> ba</span><p>Bốn</p>năm</div>"
                        + " | <p>Một <strong>hai</strong> ba</p><p>Bốn</p><p>năm</p>",
                "<section><section>Một</section>Hai</section>Ba | <p>Một</p><p>Hai</p><p>Ba</p>",
                "<ul><li>Một<div>Hai</div></li></ul> | <ul><li>Một<p>Hai</p></li></ul>",
                // Nothing in it, and still a boundary.
                "Một<hr>Hai | <p>Một</p><p>Hai</p>",
                "Một<div></div>Hai | <p>Một</p><p>Hai</p>",
                "<ul><li>Một<hr>Hai</li><li><hr>Ba</li></ul> | <ul><li>Một<br>Hai</li><li>Ba</li></ul>",
                "<strong>Một<section><div></div></section>Hai</strong> | <strong><p>Một</p><p>Hai</p></strong>",
                "<h2>Một<b><button><hr></button></b>Hai</h2> | <h2>Một<strong><br></strong>Hai</h2>",
                // The block around the text is an inline element away from it.
                "<ul><li>Một<div><b>Hai<p>Ba</p></b></div></li></ul>"
                        + " | <ul><li>Một<strong><p>Hai</p><p>Ba</p></strong></li></ul>",
                // An empty line stays one.
                "<div>Một</div><div><br></div><div>Hai</div> | <p>Một</p><p><br></p><p>Hai</p>",
                "<p>Một</p><br><p>Hai</p> | <p>Một</p><br><p>Hai</p>"
            })
    void textOfNeighbouringBlocksStaysApart(String html, String expected) {
        assertThat(clean(html)).isEqualTo(expected);
        assertNothingRunsTogether(html, expected);
    }

    /** A browser shows them inside pre only. */
    @Test
    void theLinesOfPreformattedTextStayLines() {
        assertThat(clean("<pre>\nMột\nHai <b>ba\r\nbốn</b>\n</pre>"))
                .isEqualTo("<p>Một<br>Hai <strong>ba<br>bốn</strong></p>");
        assertThat(clean("<p>Một\nhai</p>")).isEqualTo("<p>Một\nhai</p>");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "<script>alert(1)</script>",
                "<SCRIPT SRC=https://evil.example/x.js></SCRIPT>",
                "<scr<script>ipt>alert(1)</scr</script>ipt>",
                "<style>p{background:url(javascript:alert(1))}</style>",
                "<iframe src=\"https://evil.example\"></iframe>",
                "<iframe srcdoc=\"<script>alert(1)</script>\"></iframe>",
                "<svg onload=\"alert(1)\"><script>alert(1)</script></svg>",
                "<svg><a xlink:href=\"javascript:alert(1)\"><text>x</text></a></svg>",
                "<math><mtext><table><mglyph><style><img src=x onerror=alert(1)></style></mglyph></table></mtext></math>",
                "<noscript><p title=\"</noscript><img src=x onerror=alert(1)>\"></noscript>",
                "<template><img src=x onerror=alert(1)></template>",
                "<img src=\"x\" onerror=\"alert(1)\">",
                "<img src=\"https://cdn.oks.vn/a.jpg\" onerror=\"alert(1)\" onload=alert(1)>",
                "<img/src=\"https://cdn.oks.vn/a.jpg\"/onerror=alert(1)>",
                "<img src=\"https://cdn.oks.vn/a.jpg\" alt=\"&quot; onerror=&quot;alert(1)\">",
                "<object data=\"javascript:alert(1)\"></object><embed src=\"javascript:alert(1)\">",
                "<form action=\"javascript:alert(1)\"><button formaction=\"javascript:alert(1)\">x</button></form>",
                "<meta http-equiv=\"refresh\" content=\"0;url=javascript:alert(1)\"><base href=\"https://evil.example\">",
                "<table background=\"javascript:alert(1)\"><tr><td background=\"javascript:alert(1)\">x</td></tr></table>",
                "<p style=\"position:fixed;top:0\" onclick=alert(1)>x</p>",
                "<!--><img src=x onerror=alert(1)>-->",
                "<![CDATA[<img src=x onerror=alert(1)>]]>"
            })
    void nothingThatRunsIsLeft(String html) {
        String clean = clean("<p>Mô tả</p>" + html);

        assertThat(clean).startsWith("<p>Mô tả</p>");
        assertAllowed(clean);
    }

    /** Each one is a link in some browser, or was; a relative one leads to an address of the site that the text cannot know. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "javascript:alert(1)",
                "JaVaScRiPt:alert(1)",
                " javascript:alert(1)",
                "&#1;javascript:alert(1)",
                "java\tscript:alert(1)",
                "java\nscript:alert(1)",
                "java&#x0A;script:alert(1)",
                "java&Tab;script:alert(1)",
                "javascript&colon;alert(1)",
                "&#106;&#97;&#118;&#97;&#115;&#99;&#114;&#105;&#112;&#116;&#58;alert(1)",
                "&#x6A&#x61&#x76&#x61&#x73&#x63&#x72&#x69&#x70&#x74&#x3A;alert(1)",
                "javascript://https://oks.com.vn/%0Aalert(1)",
                "vbscript:msgbox(1)",
                "data:text/html,<script>alert(1)</script>",
                "data:text/html;base64,PHNjcmlwdD5hbGVydCgxKTwvc2NyaXB0Pg==",
                "blob:https://oks.com.vn/1",
                "file:///etc/passwd",
                "ftp://evil.example/x",
                "view-source:https://oks.com.vn",
                "//evil.example/x",
                "\\\\evil.example\\x",
                "/admin",
                "san-pham",
                "?q=1",
                "#top",
                "https:",
                "https:evil.example",
                "https:///evil.example",
                // Browsers read the host before the backslash, URL libraries the one after it.
                "https://evil.example\\@oks.com.vn/",
                ""
            })
    void anAddressOfAnotherKindMakesNoLinkAndNoPicture(String address) {
        assertThat(clean("<p>Xem <a href=\"" + address + "\">ở đây</a></p>")).isEqualTo("<p>Xem ở đây</p>");
        assertThat(clean("<p>Ảnh<img src=\"" + address + "\" alt=\"x\"></p>")).isEqualTo("<p>Ảnh</p>");
    }

    /** jsoup 1.24.1 fails inside its own parser here, with an index that is out of bounds. */
    @Test
    void anUnreadableDescriptionIsRefused() {
        assertThatThrownBy(() -> clean("<b><div><p>".repeat(520) + "text"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CatalogErrorCode.INVALID_PRODUCT))
                .hasCauseInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void importedPicturesGetTheAddressTheyAreToHave() {
        Imported imported = sanitizer.sanitizeImported(
                "<p>http://cdn.oks.vn/ <a href=\"http://cdn.oks.vn/\">x</a>"
                        + "<img alt=\"a > b\" src=\"http://cdn.oks.vn/a.jpg?v=1&amp;w=2\"></p>",
                address -> address.replace("http://cdn.oks.vn/", "https://cdn.oks.vn/"));

        // The text and the link are no pictures.
        assertThat(imported.html())
                .isEqualTo("<p>http://cdn.oks.vn/ <a href=\"http://cdn.oks.vn/\" rel=\"noopener nofollow\">x</a>"
                        + "<img alt=\"a &gt; b\" src=\"https://cdn.oks.vn/a.jpg?v=1&amp;w=2\"></p>");
        assertThat(imported.droppedPictures()).isEmpty();
    }

    @Test
    void everyImportedPictureThatIsDroppedIsReported() {
        String kept = "<img src=\"https://cdn.oks.vn/kept.jpg\">";

        Imported imported = sanitizer.sanitizeImported(
                "<p>Ảnh" + kept + "</p><div><img src=\"http://other.example/a.jpg\"></div>"
                        + "<img src=\"//other.example/b.jpg\"><img src=\"/c.jpg\"><img data-src=\"https://cdn.oks.vn/d.jpg\">"
                        + "<img src=\"data:image/png;base64," + "A".repeat(5000) + "\">",
                UnaryOperator.identity());

        assertThat(imported.html()).isEqualTo("<p>Ảnh" + kept + "</p>");
        assertThat(imported.droppedPictures())
                .hasSize(5)
                .startsWith("http://other.example/a.jpg", "//other.example/b.jpg", "/c.jpg", "")
                .last()
                .asString()
                .startsWith("data:image/png")
                .hasSizeLessThan(300);
    }

    /** The first is how pages load pictures late: the address is only in what is for browsers without scripts. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "<noscript>%s</noscript>",
                "<object data=a.swf>%s</object>",
                "<template><p>%s</p></template>",
                "<object><noscript>%s</noscript></object>"
            })
    void aPictureInsideAnElementThatIsRemovedIsReported(String around) {
        Imported imported = sanitizer.sanitizeImported(
                "<p>Chữ</p>" + around.formatted("<img src=\"https://cdn.oks.vn/a.jpg\">"), UnaryOperator.identity());

        assertThat(imported.html()).isEqualTo("<p>Chữ</p>");
        assertThat(imported.droppedPictures()).containsExactly("https://cdn.oks.vn/a.jpg");
    }

    @Test
    void nothingImportedIsNothing() {
        assertThat(sanitizer.sanitizeImported(null, UnaryOperator.identity())).isEqualTo(new Imported(null, List.of()));
    }

    /** Browsers do not load them into an https page, and only links may lead to a telephone. */
    @ParameterizedTest
    @ValueSource(strings = {"http://cdn.oks.vn/a.jpg", "tel:+84901234567", "mailto:oks@oks.com.vn"})
    void aPictureIsHttpsOnly(String address) {
        assertThat(clean("<p>Ảnh<img src=\"" + address + "\"></p>")).isEqualTo("<p>Ảnh</p>");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://emro.com.vn/a.htm",
                "http://emro.com.vn/a.htm",
                // Look like links to OKS and are not.
                "https://oks.com.vn.evil.example/",
                "https://oks.com.vn@evil.example/",
                "https://evil.example/oks.com.vn"
            })
    void aLinkToAnotherSiteSaysSo(String address) {
        assertThat(link("<a href=\"" + address + "\" rel=\"opener\" target=\"_blank\">x</a>")
                        .attr("rel"))
                .isEqualTo("noopener nofollow");
    }

    /** With nofollow, the site would tell search engines not to trust its own pages. */
    @ParameterizedTest
    @ValueSource(strings = {"https://oks.com.vn/passbox", "http://www.oks.com.vn", "https://WWW.OKS.com.vn/a?b=1#c"})
    void aLinkToTheSiteItselfHasNoRel(String address) {
        assertThat(link("<a href=\"" + address + "\" rel=\"nofollow\">x</a>").hasAttr("rel"))
                .isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1001", "99999999999", "2px", "a", ""})
    void aSizeThatMakesNoSenseIsDropped(String size) {
        assertThat(clean("<table><tbody><tr><td colspan=\"" + size + "\">x</td></tr></tbody></table>"))
                .isEqualTo("<table><tbody><tr><td>x</td></tr></tbody></table>");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                " \n\t",
                "<p></p>",
                "<p>&nbsp;</p>\n<p><br></p>",
                "<p><strong> </strong>&#8203;&#xFEFF;</p>",
                "<table><tr><td></td></tr></table>",
                "<script>alert(1)</script>",
                "<img src=\"http://cdn.oks.vn/a.jpg\">",
                "<!-- nothing -->"
            })
    void nothingToSeeIsNull(String html) {
        assertThat(sanitizer.sanitize(html)).isNull();
    }

    @Test
    void noDescriptionStaysNone() {
        assertThat(sanitizer.sanitize(null)).isNull();
    }

    @Test
    void aPictureAloneIsSomethingToSee() {
        assertThat(clean("<img src=\"https://cdn.oks.vn/a.jpg\">")).isEqualTo("<img src=\"https://cdn.oks.vn/a.jpg\">");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                // Without the element between them, a browser reads the two as neighbours.
                "<a href=\"https://a.example\">1<object><a href=\"https://b.example\">2</a></object></a>",
                "<p>1<button><p>2</p></button></p>",
                "<p>1<object><table><tr><td>2</td></tr></table></object></p>",
                "<table><div>1</div><tr><td>2</td></tr></table>",
                "<table><tr><td><table><tr><td>1</td></tr></table></td></tr></table>",
                "<h2><h3>1</h3></h2>",
                "<li>1<li>2",
                "<p><a href=\"https://a.example/đường dẫn?a=1&b=2\">x</a></p>",
                "&amp;lt;script&amp;gt;",
                "  <p> a </p>\r\n<p>b</p>  "
            })
    void sanitisingAgainChangesNothing(String html) {
        String once = clean(html);

        assertThat(sanitizer.sanitize(once)).isEqualTo(once);
        assertAllowed(once);
    }

    /** Pieces put together at random find the combinations nobody thought of. The seed is fixed: a failure repeats. */
    @Test
    void anyMixtureIsSafeAndStable() {
        List<String> pieces = List.of(
                "<p>",
                "</p>",
                "<div>",
                "</div>",
                "<b>",
                "</b>",
                "<i>",
                "<table>",
                "</table>",
                "<tr>",
                "<td colspan=2>",
                "</td>",
                "<ul>",
                "<li>",
                "</ul>",
                "<h1>",
                "</h1>",
                "<h5>",
                "<svg>",
                "</svg>",
                "<math>",
                "<mtext>",
                "<style>",
                "</style>",
                "<script>",
                "</script>",
                "<!--",
                "-->",
                "<select>",
                "<option>",
                "<button>",
                "<object>",
                "</object>",
                "<template>",
                "</template>",
                "<noscript>",
                "</noscript>",
                "<textarea>",
                "</textarea>",
                "<title>",
                "</title>",
                "<caption>",
                "<iframe>",
                "</iframe>",
                "<form>",
                "<o:p>",
                "<pre>\n",
                "</pre>",
                "<center>",
                "</center>",
                "<section>",
                "</section>",
                "<article>",
                "<blockquote>",
                "</blockquote>",
                "<address>",
                "<dl>",
                "<dt>",
                "<dd>",
                "</dl>",
                "<figure>",
                "<figcaption>",
                "</figure>",
                "<fieldset>",
                "<legend>",
                "</legend>",
                "<details>",
                "<summary>",
                "<menu>",
                "<hr>",
                "<br>",
                "<span>",
                "</span>",
                "<sup>",
                "</sup>",
                "một\nhai",
                "<a href=\"https://a.example\">",
                "<a href=\"javascript:alert(1)\">",
                "</a>",
                "<foreignObject>",
                "<img src=\"https://cdn.oks.vn/a.jpg\" onerror=alert(1)>",
                "<img src=x onerror=alert(1)>",
                "chữ",
                " ",
                "&lt;script&gt;",
                "&nbsp;",
                "\"",
                "'",
                "<",
                ">",
                "\0",
                "<a title=\"",
                "<![CDATA[",
                "]]>");
        Random random = new Random(20261224);
        for (int i = 0; i < 40_000; i++) {
            StringBuilder html = new StringBuilder();
            for (int length = 1 + random.nextInt(12); length > 0; length--) {
                html.append(pieces.get(random.nextInt(pieces.size())));
            }
            // Deep templates have a test of their own: the parser fails on them, also when this test calls it.
            if (random.nextInt(100) == 0 && html.indexOf("template") < 0) {
                html.repeat(html.toString(), random.nextInt(600));
            }
            String once = sanitizer.sanitize(html.toString());
            if (once != null) {
                assertThat(sanitizer.sanitize(once)).as(html.toString()).isEqualTo(once);
                assertAllowed(once);
                assertNothingRunsTogether(html.toString(), once);
                assertThat(depthOf(once)).isLessThanOrEqualTo(DEEPEST);
            }
        }
    }

    /** Taking tens of thousands of them out one at a time once took ten seconds. */
    @Test
    void aDescriptionFullOfUselessLinksIsCleanedQuickly() {
        String html = "<a>".repeat(66_000) + "x";

        assertThat(assertTimeout(Duration.ofSeconds(5), () -> sanitizer.sanitize(html)))
                .isEqualTo("x");
    }

    @ParameterizedTest
    @ValueSource(strings = {"<div>x<p>y</p></div>", "x<hr>", "<td>x<hr>", "<section>x", "<pre>\n\nx\n", "x<p>y</p>"})
    void aLongDescriptionMadeOfBlocksIsCleanedQuickly(String piece) {
        String html = piece.repeat(200_000 / piece.length());

        assertThat(assertTimeout(Duration.ofSeconds(5), () -> sanitizer.sanitize(html)))
                .contains("x");
    }

    /**
     * The parser closes what is nested more than 512 deep, and then opens it again and again. The numbers of repetitions are
     * those around which one of the pieces gets there, and the last fills a description.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "<b>x<hr>",
                "<i>x<hr>",
                "<sup>x<hr>",
                "<b><i>x<hr>",
                "<b>x<div>y</div>",
                "<b>x",
                "<table><tr><td>x",
                "<table><tr><td><b>x<hr>",
                "<table><caption>x",
                "<ul><li>x",
                "<ul>x",
                "<li>x<section>",
                "<h2>x<div>",
                "<blockquote><b>x"
            })
    void deepNestingIsFlattened(String piece) {
        for (int times : List.of(33, 128, 131, 257, 260, 511, 515, 200_000 / piece.length())) {
            String html = piece.repeat(times);

            String once = assertTimeout(Duration.ofSeconds(15), () -> clean(html));

            assertThat(once.equals(sanitizer.sanitize(once)))
                    .as("%s, %d times", piece, times)
                    .isTrue();
            assertThat(once.length()).as("%s, %d times", piece, times).isLessThan(2 * html.length() + 2_000);
            assertThat(depthOf(once)).as("%s, %d times", piece, times).isLessThanOrEqualTo(DEEPEST);
            assertNothingRunsTogether(html, once);
            if (times < 1_000) {
                assertAllowed(once);
            }
        }
    }

    /** The parser loses track of them where it closes what is too deep, and throws. */
    @ParameterizedTest
    @ValueSource(strings = {"<template>", "<template><svg>", "<TEMPLATE\n>x<b><svg>"})
    void deepTemplatesAreDroppedLikeAnyOther(String piece) {
        String html = "<p>Mô tả</p>" + piece.repeat(600);

        assertThat(clean(html)).isEqualTo("<p>Mô tả</p>");
        assertThat(clean(html + "</template>".repeat(600) + "<p>Hai</p>")).startsWith("<p>Mô tả</p>");
    }

    /** More than any description needs: a table in a table in a list, with text that is marked twice. */
    @Test
    void nestingThatSomeoneCouldHaveMeantStays() {
        String cell = "<td><p><strong><em>x<sup>2<sup>3</sup></sup></em></strong></p></td>";
        String table = "<table><tbody><tr>" + cell + "</tr></tbody></table>";
        String nested = "<table><tbody><tr><td>" + table + "</td></tr></tbody></table>";
        String html = "<ul><li>1<ul><li>2<ul><li>3" + nested + "</li></ul></li></ul></li></ul>";

        assertThat(clean(html)).isEqualTo(html);
    }

    private static int depthOf(String html) {
        AtomicInteger deepest = new AtomicInteger();
        Jsoup.parseBodyFragment(html).body().traverse((node, depth) -> deepest.accumulateAndGet(depth, Math::max));
        return deepest.get();
    }

    private String clean(String html) {
        String clean = sanitizer.sanitize(html);
        assertThat(clean).isNotNull();
        return Objects.requireNonNull(clean);
    }

    private Element link(String html) {
        Element link = Jsoup.parseBodyFragment(clean(html)).selectFirst("a");
        assertThat(link).isNotNull();
        return Objects.requireNonNull(link);
    }

    private static void assertAllowed(String clean) {
        for (Element element : Jsoup.parseBodyFragment(clean).body().getAllElements()) {
            if (element.normalName().equals("body")) {
                continue;
            }
            assertThat(ALLOWED).as(clean).containsKey(element.tagName());
            assertThat(ALLOWED.get(element.tagName()))
                    .as(clean)
                    .containsAll(element.attributes().asList().stream()
                            .map(Attribute::getKey)
                            .toList());
            if (element.hasAttr("href")) {
                assertThat(element.attr("href")).matches("(?s)(https?://|mailto:|tel:).+");
            }
            if (element.hasAttr("src")) {
                assertThat(element.attr("src")).startsWith("https://");
            }
        }
    }

    /** All the text is still there, and wherever a new line began in the source, one begins in the result. */
    private static void assertNothingRunsTogether(String html, String clean) {
        Lines before = Lines.of(html);
        Lines after = Lines.of(clean);
        assertThat(after.text()).as(html).isEqualTo(before.text());
        // Not with containsAll of AssertJ, which searches the whole set for every element.
        if (!after.starts().containsAll(before.starts())) {
            assertThat(after.starts()).as("%s became %s", html, clean).containsAll(before.starts());
        }
    }

    /**
     * The text without its spaces, and the places in it where a browser starts a new line or a new cell.
     */
    private record Lines(String text, Set<Integer> starts) {

        private static final Set<String> BREAKS = Set.of(
                ("address article aside blockquote br caption center dd details dialog dir div dl dt fieldset figcaption figure"
                                + " footer form h1 h2 h3 h4 h5 h6 header hgroup hr legend li listing main menu nav ol optgroup"
                                + " option p pre search section summary table tbody td tfoot th thead tr ul xmp")
                        .split(" "));

        static Lines of(String html) {
            Element body = Jsoup.parseBodyFragment(html).body();
            body.select("script, style, iframe, object, embed, template, noscript, svg, math, title, textarea, select")
                    .remove();
            StringBuilder text = new StringBuilder();
            Set<Integer> starts = new TreeSet<>();
            body.traverse(new NodeVisitor() {
                @Override
                public void head(Node node, int depth) {
                    if (node instanceof TextNode words) {
                        boolean preformatted = inPre(words);
                        words.getWholeText().codePoints().forEach(character -> {
                            if (preformatted && character == '\n') {
                                starts.add(text.length());
                            }
                            if (!Character.isWhitespace(character) && !Character.isSpaceChar(character)) {
                                text.appendCodePoint(character);
                            }
                        });
                    }
                    breakAt(node);
                }

                @Override
                public void tail(Node node, int depth) {
                    breakAt(node);
                }

                private boolean inPre(Node node) {
                    return node.parent() instanceof Element parent && parent.closest("pre") != null;
                }

                private void breakAt(Node node) {
                    if (BREAKS.contains(node.normalName())) {
                        starts.add(text.length());
                    }
                }
            });
            // Nothing can run together at either end.
            starts.remove(0);
            starts.remove(text.length());
            return new Lines(text.toString(), starts);
        }
    }

    private static String withoutSpaces(String html) {
        return html.replaceAll("\\s+", "");
    }

    private static String resource(String name) {
        try {
            return new ClassPathResource("catalog/" + name).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
