package vn.oks.catalog.adapter.out.html;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Range;
import org.jsoup.parser.Parser;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import vn.oks.catalog.application.port.out.DescriptionPictures;
import vn.oks.media.Picture;

/**
 * Reads the HTML with jsoup, but does not let it write the result: it says where each picture is in the text, and only that
 * part is replaced.
 */
@Component
class JsoupDescriptionPictures implements DescriptionPictures {

    private static final Pattern PIXELS = Pattern.compile("[1-9][0-9]{0,4}");

    @Override
    public Set<String> addressesIn(@Nullable String html) {
        return html == null
                ? Set.of()
                : picturesIn(html).stream()
                        .map(JsoupDescriptionPictures::address)
                        .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public @Nullable String withPictures(@Nullable String html, Map<String, Picture> ready) {
        if (html == null || ready.isEmpty()) {
            return html;
        }
        StringBuilder page = new StringBuilder(html.length());
        int copied = 0;
        for (Element image : picturesIn(html)) {
            Picture picture = ready.get(address(image));
            if (picture != null) {
                Range place = image.sourceRange();
                page.append(html, copied, place.startPos()).append(shown(picture, image));
                copied = place.endPos();
            }
        }
        return page.append(html, copied, html.length()).toString();
    }

    /** In the order of the text, which is not always the one of the document: a parser moves what a table may not hold. */
    private static List<Element> picturesIn(String html) {
        return Parser.htmlParser().setTrackPosition(true).parseInput(html, "").select("img").stream()
                .sorted(Comparator.comparingInt(image -> image.sourceRange().startPos()))
                .toList();
    }

    /** As it is, spaces included: what is recorded must be what is found again. */
    private static String address(Element image) {
        return image.attr("src");
    }

    private static String shown(Picture picture, Element image) {
        Document page = Document.createShell("");
        page.outputSettings().prettyPrint(false).charset(StandardCharsets.UTF_8);
        Element shown = page.body().appendElement("picture");
        shown.appendElement("source")
                .attr("type", "image/avif")
                .attr(
                        "srcset",
                        picture.variants().stream()
                                .map(variant -> variant.url() + " " + variant.width() + "w")
                                .collect(Collectors.joining(", ")));
        // An editor may have made it smaller or larger than it is. The height follows from the proportions of the file.
        String wanted = image.attr("width");
        int width = PIXELS.matcher(wanted).matches() ? Integer.parseInt(wanted) : picture.width();
        long height = Math.max(1, Math.round((double) picture.height() * width / picture.width()));
        shown.appendChild(image.clone()
                .attr("src", picture.fallbackUrl())
                .attr("width", String.valueOf(width))
                .attr("height", String.valueOf(height)));
        return shown.outerHtml();
    }
}
