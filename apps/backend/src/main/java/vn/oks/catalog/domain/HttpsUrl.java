package vn.oks.catalog.domain;

import java.net.URI;
import java.net.URISyntaxException;
import org.jmolecules.ddd.annotation.ValueObject;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.text.Texts;

/**
 * An absolute https address. It ends up in the pages as a link or an image, so nothing else is let in: neither
 * {@code javascript:} nor plain http, which a browser refuses to load into an https page.
 */
@ValueObject
public record HttpsUrl(String value) {

    private static final int MAX_LENGTH = 2000;

    public HttpsUrl {
        if (value.length() > MAX_LENGTH || !Texts.isStorable(value) || !isHttps(value)) {
            throw new DomainException(CatalogErrorCode.INVALID_PRODUCT, "An address must be an absolute https URL.");
        }
    }

    private static boolean isHttps(String text) {
        // Exactly in lower case, as the database checks it too.
        if (!text.startsWith("https://")) {
            return false;
        }
        try {
            URI uri = new URI(text);
            // Without a host it is no address; with a user name it looks like the address of somebody else.
            return uri.getHost() != null && uri.getRawUserInfo() == null;
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
