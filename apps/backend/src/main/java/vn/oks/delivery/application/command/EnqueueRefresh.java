package vn.oks.delivery.application.command;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.events.CategoriesChanged;
import vn.oks.catalog.events.ProductsChanged.CategoryPage;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.delivery.application.RefreshPagesJob;
import vn.oks.shared.jobs.BackgroundJobs;

/**
 * Asks for the pages of changed products and categories to be refreshed. Any process may do so, whether or not it knows a
 * storefront: the worker that runs the job decides.
 */
@Service
public class EnqueueRefresh {

    /** The tag of the list of all products. */
    private static final String ALL_PRODUCTS = "products";

    private static final String PATH_OF_ALL_PRODUCTS = "/collections/all";

    /** The storefront refuses a request with more. */
    private static final int MAX_TAGS = 100;

    private final BackgroundJobs jobs;

    EnqueueRefresh(BackgroundJobs jobs) {
        this.jobs = jobs;
    }

    /** Takes part in the transaction of the change: the jobs are there exactly when the change is. */
    @Transactional
    public void execute(List<Change> changes) {
        Map<String, String> categorySlugs = new HashMap<>();
        for (Change change : changes) {
            change.categories().forEach(category -> categorySlugs.put(tagOf(category), category.slug()));
        }
        withLists(jobsFor(changes), categorySlugs).forEach(jobs::enqueue);
    }

    /**
     * As {@link #execute}, after categories were added or changed. The pages of all categories are requested, and the list of
     * all products: there are a few dozen, and any of them can show what has changed.
     */
    @Transactional
    public void ofCategories(CategoriesChanged event) {
        List<List<String>> parts = divided(event.slugs().stream().sorted().toList(), MAX_TAGS - 1);
        for (List<String> some : parts.isEmpty() ? List.of(List.<String>of()) : parts) {
            List<String> tags = new ArrayList<>(List.of("categories"));
            some.forEach(slug -> tags.add("slug:" + slug));
            boolean last = parts.isEmpty() || some.equals(parts.getLast());
            Set<String> slugs = new LinkedHashSet<>(some);
            if (last) {
                event.allCategories().stream()
                        .filter(slug -> !event.slugs().contains(slug))
                        .sorted()
                        .forEach(slugs::add);
            }
            jobs.enqueue(
                    new RefreshPagesJob(tags, List.copyOf(slugs), last ? List.of(PATH_OF_ALL_PRODUCTS) : List.of()));
        }
    }

    /**
     * Adds the pages of the lists whose tags the jobs drop. Every job of an import has the same few categories, because the
     * related products on its pages need them dropped; their own pages are requested once, by the last job that has the tag. Any
     * would do, since all of the changes are stored before the first job runs, and after the last one the page is the least
     * likely to be dropped again. Within that job they come after the products, to be the first that are left out when the
     * time for the warm-up is over.
     *
     * @param categorySlugs by tag
     */
    private static List<RefreshPagesJob> withLists(List<RefreshPagesJob> jobs, Map<String, String> categorySlugs) {
        List<RefreshPagesJob> complete = new ArrayList<>();
        Set<String> done = new HashSet<>();
        for (RefreshPagesJob job : jobs.reversed()) {
            List<String> slugs = new ArrayList<>(job.slugs());
            List<String> paths = new ArrayList<>();
            for (String tag : job.tags()) {
                if (!done.add(tag)) {
                    continue;
                }
                String category = categorySlugs.get(tag);
                if (category != null) {
                    slugs.add(category);
                } else if (tag.equals(ALL_PRODUCTS)) {
                    paths.add(PATH_OF_ALL_PRODUCTS);
                }
            }
            complete.addFirst(new RefreshPagesJob(job.tags(), slugs, paths));
        }
        return complete;
    }

    private static String tagOf(CategoryPage category) {
        return "category:" + category.id();
    }

    /** With the pages of the products only. */
    private static List<RefreshPagesJob> jobsFor(List<Change> changes) {
        List<RefreshPagesJob> full = new ArrayList<>();
        Set<String> tags = new LinkedHashSet<>();
        Set<String> slugs = new LinkedHashSet<>();
        for (Change change : changes) {
            for (RefreshPagesJob part : partsOf(change)) {
                Set<String> together = new LinkedHashSet<>(tags);
                together.addAll(part.tags());
                if (together.size() > MAX_TAGS) {
                    full.add(new RefreshPagesJob(List.copyOf(tags), List.copyOf(slugs), List.of()));
                    together = new LinkedHashSet<>(part.tags());
                    slugs = new LinkedHashSet<>();
                }
                tags = together;
                slugs.addAll(part.slugs());
            }
        }
        if (!tags.isEmpty()) {
            full.add(new RefreshPagesJob(List.copyOf(tags), List.copyOf(slugs), List.of()));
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
            lists.add(ALL_PRODUCTS);
        }
        change.categories().stream().map(EnqueueRefresh::tagOf).sorted().forEach(lists::add);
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
            parts.add(new RefreshPagesJob(tags, some, List.of()));
        }
        return parts;
    }

    private static List<RefreshPagesJob> partsOf(List<String> lists) {
        return divided(lists, MAX_TAGS).stream()
                .map(some -> new RefreshPagesJob(some, List.of(), List.of()))
                .toList();
    }

    private static List<List<String>> divided(List<String> all, int size) {
        return IntStream.iterate(0, from -> from < all.size(), from -> from + size)
                .mapToObj(from -> all.subList(from, Math.min(from + size, all.size())))
                .toList();
    }
}
