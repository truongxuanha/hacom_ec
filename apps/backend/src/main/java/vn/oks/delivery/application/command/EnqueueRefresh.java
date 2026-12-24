package vn.oks.delivery.application.command;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.delivery.application.RefreshPagesJob;
import vn.oks.shared.jobs.BackgroundJobs;

/**
 * Asks for the pages of changed products and categories to be refreshed. Any process may do so, whether or not it knows a
 * storefront: the worker that runs the job decides.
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

    /** As {@link #execute}, after categories were added or changed: these addresses, and every page that shows categories. */
    @Transactional
    public void ofCategories(Set<String> categorySlugs) {
        divided(categorySlugs.stream().sorted().toList(), MAX_TAGS - 1).stream()
                .map(some -> new RefreshPagesJob(
                        Stream.concat(Stream.of("categories"), some.stream().map(slug -> "slug:" + slug))
                                .toList(),
                        some))
                .forEach(jobs::enqueue);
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
     * One part, unless the product has had so many slugs, or is on so many lists, that the tags do not fit into one job.
     * <p>
     * Many slugs: each part has the tags of the product and its lists again, because jobs run in any order and the page of a
     * slug needs them. Lists that would take up most of every such part are divided on their own instead. The page of a slug
     * can then be requested before the related products on it are dropped: the storefront has them right as soon as the other
     * job has run, the edge cache when its copy expires.
     */
    private static List<RefreshPagesJob> partsOf(Change change) {
        List<String> lists = new ArrayList<>();
        if (change.listed()) {
            lists.add("products");
        }
        change.categoryIds().stream().sorted().map(id -> "category:" + id).forEach(lists::add);
        List<String> slugs = change.slugs().stream().sorted().toList();
        if (slugs.isEmpty()) {
            return partsOf(lists);
        }
        List<String> shared = new ArrayList<>();
        shared.add("product:" + change.productId());
        List<RefreshPagesJob> parts = new ArrayList<>();
        if (1 + lists.size() + slugs.size() <= MAX_TAGS || lists.size() < MAX_TAGS / 2) {
            shared.addAll(lists);
        } else {
            parts.addAll(partsOf(lists));
        }
        for (List<String> some : divided(slugs, MAX_TAGS - shared.size())) {
            List<String> tags = new ArrayList<>(shared);
            some.forEach(slug -> tags.add("slug:" + slug));
            parts.add(new RefreshPagesJob(tags, some));
        }
        return parts;
    }

    private static List<RefreshPagesJob> partsOf(List<String> lists) {
        return divided(lists, MAX_TAGS).stream()
                .map(some -> new RefreshPagesJob(some, List.of()))
                .toList();
    }

    private static List<List<String>> divided(List<String> all, int size) {
        return IntStream.iterate(0, from -> from < all.size(), from -> from + size)
                .mapToObj(from -> all.subList(from, Math.min(from + size, all.size())))
                .toList();
    }
}
