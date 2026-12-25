package vn.oks.delivery.application;

import java.util.List;
import vn.oks.shared.jobs.BackgroundJob;

/**
 * Makes the caches forget these pages and fill up again.
 *
 * @param tags what the storefront has to drop, at most as many as it takes in one request
 * @param slugs the pages {@code /<slug>} to request again; the tags of each are among {@code tags}, so that none is
 *     requested before it was dropped. Except for a product in so many categories that their tags do not fit in beside its
 *     own: those are in jobs of their own, which can run later
 */
public record RefreshPagesJob(List<String> tags, List<String> slugs) implements BackgroundJob {

    public RefreshPagesJob {
        tags = List.copyOf(tags);
        slugs = List.copyOf(slugs);
    }
}
