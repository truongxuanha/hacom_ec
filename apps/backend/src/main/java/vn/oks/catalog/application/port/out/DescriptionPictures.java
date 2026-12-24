package vn.oks.catalog.application.port.out;

import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import vn.oks.media.Picture;

/**
 * The pictures in the description of a product, whose HTML is as {@link HtmlSanitizer} returns it. An address is always the
 * text a browser reads from the HTML, with a plain {@code &} for {@code &amp;}.
 */
public interface DescriptionPictures {

    /** The addresses its pictures have. */
    Set<String> addressesIn(@Nullable String html);

    /**
     * Shows the pictures of our own storage in place of those they were made from; everything else stays as it is, character
     * by character. For the page only: the sanitizer would take them out again.
     *
     * @param ready by the address the picture has in the description; one that is not there stays as it is
     */
    @Nullable
    String withPictures(@Nullable String html, Map<String, Picture> ready);
}
