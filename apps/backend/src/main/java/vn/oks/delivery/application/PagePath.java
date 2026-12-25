package vn.oks.delivery.application;

import java.util.List;

/**
 * Where a page is on the site, whatever the address of the site.
 *
 * @param segments what is between the slashes, not encoded
 */
public record PagePath(List<String> segments) {

    /** @throws IllegalArgumentException when a segment is empty or stands for another place, as {@code ..} does */
    public PagePath {
        segments = List.copyOf(segments);
        if (segments.isEmpty()
                || segments.stream().anyMatch(part -> part.isEmpty() || part.equals(".") || part.equals(".."))) {
            throw new IllegalArgumentException("Not the path of a page: " + segments);
        }
    }

    /** One segment below the root, whatever the slug holds. */
    public static PagePath ofSlug(String slug) {
        return new PagePath(List.of(slug));
    }

    /** @param path with a slash at the start and none at the end */
    public static PagePath parse(String path) {
        if (!path.startsWith("/")) {
            throw new IllegalArgumentException("Not the path of a page: " + path);
        }
        return new PagePath(List.of(path.substring(1).split("/", -1)));
    }

    @Override
    public String toString() {
        return "/" + String.join("/", segments);
    }
}
