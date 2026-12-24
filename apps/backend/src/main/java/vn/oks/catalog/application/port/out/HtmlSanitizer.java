package vn.oks.catalog.application.port.out;

import org.jspecify.annotations.Nullable;

/**
 * Makes the HTML of a description safe to put into a public page as it is. Everything that writes a description passes it
 * through here first, whatever it comes from.
 */
public interface HtmlSanitizer {

    /**
     * Keeps the allowed elements and attributes and drops the rest; the text stays, except that of scripts and the like.
     * Sanitising the result again gives the same result, so it can be compared with a stored description.
     *
     * @return null when there is nothing to see in it: no text and no picture
     */
    @Nullable
    String sanitize(@Nullable String html);
}
