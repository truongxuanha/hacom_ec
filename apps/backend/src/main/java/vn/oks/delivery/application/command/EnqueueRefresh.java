package vn.oks.delivery.application.command;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.delivery.application.RefreshPagesJob;
import vn.oks.shared.jobs.BackgroundJobs;

/**
 * Asks for the pages of changed products to be refreshed. Any process may do so, whether or not it knows a storefront: the
 * worker that runs the job decides.
 */
@Service
public class EnqueueRefresh {

    /** The storefront refuses a request with more. */
    private static final int MAX_TAGS = 100;

    private final BackgroundJobs jobs;

    EnqueueRefresh(BackgroundJobs jobs) {
        this.jobs = jobs;
    }

    /** Takes part in the transaction of the change: the jobs are there exactly when the change is. */
    @Transactional
    public void execute(List<Change> changes) {
        jobsFor(changes).forEach(jobs::enqueue);
    }

    private static List<RefreshPagesJob> jobsFor(List<Change> changes) {
        List<RefreshPagesJob> full = new ArrayList<>();
        Set<String> tags = new LinkedHashSet<>();
        Set<String> slugs = new LinkedHashSet<>();
        for (Change change : changes) {
            for (RefreshPagesJob part : partsOf(change)) {
                Set<String> together = new LinkedHashSet<>(tags);
                together.addAll(part.tags());
                if (together.size() > MAX_TAGS) {
                    full.add(new RefreshPagesJob(List.copyOf(tags), List.copyOf(slugs)));
                    together = new LinkedHashSet<>(part.tags());
                    slugs = new LinkedHashSet<>();
                }
                tags = together;
                slugs.addAll(part.slugs());
            }
        }
        if (!tags.isEmpty()) {
            full.add(new RefreshPagesJob(List.copyOf(tags), List.copyOf(slugs)));
        }
        return full;
    }

    /**
     * One part, unless the product has had so many slugs that their tags do not fit into one job. Then each part has the
     * tags of the product and its categories again: jobs run in any order, and the page of a slug needs all three.
     */
    private static List<RefreshPagesJob> partsOf(Change change) {
        List<String> shared = new ArrayList<>();
        shared.add("product:" + change.productId());
        change.categoryIds().stream().sorted().map(id -> "category:" + id).forEach(shared::add);
        List<String> slugs = change.slugs().stream().sorted().toList();

        int room = MAX_TAGS - shared.size();
        Assert.isTrue(room > 0, "A change with so many categories leaves no room for a slug");
        List<RefreshPagesJob> parts = new ArrayList<>();
        int from = 0;
        do {
            List<String> some = slugs.subList(from, Math.min(from + room, slugs.size()));
            List<String> tags = new ArrayList<>(shared);
            some.forEach(slug -> tags.add("slug:" + slug));
            parts.add(new RefreshPagesJob(tags, some));
            from += room;
        } while (from < slugs.size());
        return parts;
    }
}
