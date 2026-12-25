package vn.oks.delivery.application;

import java.util.List;
import java.util.stream.Stream;
import vn.oks.shared.jobs.BackgroundJob;

/**
 * Makes the caches forget these pages and fill up again.
 * <p>
 * No page is requested before the tags it depends on were dropped, so they are among {@code tags}, with two exceptions. A
 * product can be in so many categories that their tags do not fit in beside its own: those are in jobs of their own, which can
 * run later. And products and categories that change together have separate jobs: a page both of them concern is requested by
 * both, and is right after the second.
 *
 * @param tags what the storefront has to drop, at most as many as it takes in one request
 * @param slugs the pages {@code /<slug>} to request again, of products and categories
 * @param paths the pages to request again that have no slug, such as {@code /collections/all}; none in a job that was stored
 *     before there were any
 */
public record RefreshPagesJob(List<String> tags, List<String> slugs, List<String> paths) implements BackgroundJob {

    public RefreshPagesJob {
        tags = List.copyOf(tags);
        slugs = List.copyOf(slugs);
        paths = paths == null ? List.of() : List.copyOf(paths);
    }

    /** Every page to request again, in this order. */
    public List<PagePath> pages() {
        return Stream.concat(
                        slugs.stream().map(PagePath::ofSlug), paths.stream().map(PagePath::parse))
                .toList();
    }
}
