package vn.oks.media;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What is known about the place Sapo keeps the pictures of the shop. To be deleted together with Sapo. */
public final class SapoPictures {

    /** It answers over https as well, but older descriptions still say http, which a browser does not load into our pages. */
    private static final Pattern OVER_HTTP = Pattern.compile("(?is)\\s*http://(bizweb\\.dktcdn\\.net/.*)");

    /** A size Sapo has made, often heavier than the original, which is at the same address without this part. */
    private static final Pattern THUMBNAIL = Pattern.compile("(?i)(https://bizweb\\.dktcdn\\.net)/thumb/[^/?#]+(/.+)");

    private SapoPictures() {}

    /** Any other address stays as it is. */
    public static String overHttps(String address) {
        Matcher picture = OVER_HTTP.matcher(address);
        return picture.matches() ? "https://" + picture.group(1) : address;
    }

    /** The addresses to try, in this order. Of a size made by Sapo the original comes first; it is not always there. */
    public static List<String> candidates(String address) {
        Matcher thumbnail = THUMBNAIL.matcher(address);
        return thumbnail.matches() ? List.of(thumbnail.group(1) + thumbnail.group(2), address) : List.of(address);
    }
}
