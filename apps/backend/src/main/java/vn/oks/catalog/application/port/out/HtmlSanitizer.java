package vn.oks.catalog.application.port.out;

import java.util.List;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;
import vn.oks.catalog.domain.CatalogErrorCode;
import vn.oks.shared.error.DomainException;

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
     * @throws DomainException {@link CatalogErrorCode#INVALID_PRODUCT} when it cannot be read as HTML at all
     */
    @Nullable
    String sanitize(@Nullable String html);

    /**
     * The same for HTML of another system, whose pictures must not get lost without a word.
     *
     * @param pictureAddress gives each picture the address it is to have, before anything is dropped
     */
    Imported sanitizeImported(@Nullable String html, UnaryOperator<String> pictureAddress);

    /**
     * @param html as {@link #sanitize} returns it
     * @param droppedPictures the addresses of the pictures that are not in it, because they cannot be shown
     */
    record Imported(@Nullable String html, List<String> droppedPictures) {

        public Imported {
            droppedPictures = List.copyOf(droppedPictures);
        }
    }
}
