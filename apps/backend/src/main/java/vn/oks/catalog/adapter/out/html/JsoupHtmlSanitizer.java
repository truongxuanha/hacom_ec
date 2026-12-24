package vn.oks.catalog.adapter.out.html;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import vn.oks.catalog.application.port.out.HtmlSanitizer;

/** Lets through what is listed here and nothing else (spec section 6). */
@Component
class JsoupHtmlSanitizer implements HtmlSanitizer {

    private static final Cleaner CLEANER = new Cleaner(new Safelist()
            .addTags("p", "h2", "h3", "h4", "ul", "ol", "li", "strong", "em", "br", "a", "img")
            .addTags("table", "caption", "thead", "tbody", "tfoot", "tr", "th", "td")
            .addAttributes("th", "colspan", "rowspan")
            .addAttributes("td", "colspan", "rowspan")
            .addAttributes("a", "href")
            .addAttributes("img", "src", "alt", "width", "height")
            .addProtocols("a", "href", "http", "https", "mailto", "tel")
            .addProtocols("img", "src", "https"));

    /**
     * Checked on top of the protocols above, which are only the start of the text: the address of a page needs a host as
     * well, or a browser completes it with the site it is on.
     */
    private static final Pattern LINK = Pattern.compile("(?is)(https?://[^\\s/\\\\?#]|mailto:|tel:).+");

    private static final Pattern PICTURE = Pattern.compile("(?is)https://[^\\s/\\\\?#].+");
    private static final Pattern CONTACT = Pattern.compile("(?is)(mailto|tel):.*");

    /** 1 to 1000, which is also where browsers stop counting the columns of a cell. */
    private static final Pattern SPAN = Pattern.compile("[1-9][0-9]{0,2}|1000");

    private static final Pattern PIXELS = Pattern.compile("[1-9][0-9]{0,4}");

    /** Elements whose content is no text of the description. */
    private static final String NOT_TEXT =
            "script, style, iframe, object, embed, template, noscript, svg, math, title, textarea, select";

    /** What says the same with an allowed element. A page has one h1, the name of the product. */
    private static final Map<String, String> REPLACED =
            Map.of("h1", "h2", "h5", "h4", "h6", "h4", "b", "strong", "i", "em");

    private static final Set<String> OWN_HOSTS = Set.of("oks.com.vn", "www.oks.com.vn");

    /**
     * Two are enough for nearly everything: one that cleans and one that finds nothing left to do. Dropping an element can
     * leave its neighbours nested in a way that is read differently the next time, which takes a few more.
     */
    private static final int MAX_PASSES = 10;

    @Override
    public @Nullable String sanitize(@Nullable String html) {
        String before = html;
        for (int pass = 0; before != null && pass < MAX_PASSES; pass++) {
            String after = clean(before);
            if (before.equals(after)) {
                return after;
            }
            before = after;
        }
        // Safe after any number of passes; at worst the next edit finds a difference.
        return before;
    }

    private static @Nullable String clean(String html) {
        Document dirty = Jsoup.parseBodyFragment(html);
        dirty.select(NOT_TEXT).remove();
        REPLACED.forEach((from, to) -> dirty.select(from).forEach(element -> element.tagName(to)));
        // A div with nothing but text is a paragraph; one around other blocks only groups them.
        for (Element div : dirty.select("div")) {
            if (div.children().stream().noneMatch(Element::isBlock)) {
                div.tagName("p");
            }
        }

        Document clean = withoutUselessAddresses(CLEANER.clean(dirty));
        for (Element link : clean.select("a[href]")) {
            if (isForeign(link.attr("href"))) {
                link.attr("rel", "noopener nofollow");
            }
        }
        clean.select("img").forEach(picture -> keepOnly(PIXELS, picture, "width", "height"));
        clean.select("td, th").forEach(cell -> keepOnly(SPAN, cell, "colspan", "rowspan"));
        if (isEmpty(clean.body())) {
            return null;
        }
        clean.outputSettings().prettyPrint(false).charset(StandardCharsets.UTF_8);
        return clean.body().html().strip();
    }

    /** Without links that lead nowhere, whose text stays, and without pictures that cannot be shown. */
    private static Document withoutUselessAddresses(Document clean) {
        List<Element> useless = clean.select("a, img").stream()
                .filter(element -> element.nameIs("img")
                        ? !PICTURE.matcher(element.attr("src")).matches()
                        : !LINK.matcher(element.attr("href")).matches())
                .toList();
        if (useless.isEmpty()) {
            return clean;
        }
        // Left to the cleaner, which goes through the document once. Taking them out one by one moves all that
        // follow each time: ten seconds for a description full of them.
        useless.forEach(element -> element.tagName("span"));
        return CLEANER.clean(clean);
    }

    private static boolean isForeign(String address) {
        return !CONTACT.matcher(address).matches() && !isOwn(address);
    }

    private static boolean isOwn(String address) {
        try {
            String host = new URI(address).getHost();
            return host != null && OWN_HOSTS.contains(host.toLowerCase(Locale.ROOT));
        } catch (URISyntaxException e) {
            // Whatever a browser makes of it, it is not one of our addresses.
            return false;
        }
    }

    private static void keepOnly(Pattern allowed, Element element, String... attributes) {
        for (String attribute : attributes) {
            if (!allowed.matcher(element.attr(attribute)).matches()) {
                element.removeAttr(attribute);
            }
        }
    }

    private static boolean isEmpty(Element body) {
        return body.selectFirst("img") == null
                && body.wholeText().codePoints().allMatch(JsoupHtmlSanitizer::isInvisible);
    }

    /** Spaces of any kind, the one that does not break and those without a width included. */
    private static boolean isInvisible(int character) {
        return Character.isWhitespace(character)
                || Character.isSpaceChar(character)
                || Character.getType(character) == Character.FORMAT;
    }
}
