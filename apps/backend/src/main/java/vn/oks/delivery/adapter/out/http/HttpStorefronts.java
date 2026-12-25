package vn.oks.delivery.adapter.out.http;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.oks.delivery.application.PagePath;
import vn.oks.delivery.application.port.out.Storefronts;
import vn.oks.platform.http.OutgoingHttp;

/** The instances of the Next.js application, each at its own address. */
final class HttpStorefronts implements Storefronts {

    private static final String KEY_HEADER = "X-OKS-Revalidate-Key";
    private static final int REVALIDATED = 204;
    private static final int SERVER_ERROR = 500;

    /** The page, the redirect of a former slug, and the page that is gone: each is rendered and cached. */
    private static final Set<Integer> WARM = Set.of(200, 308, 404);

    /** Requests in a row without an answer or with a 5xx, after which an instance is left alone: it is not well. */
    private static final int MAX_FAILURES = 3;

    private static final Logger log = LoggerFactory.getLogger(HttpStorefronts.class);

    private final List<SiteAddress> instances;
    private final String key;
    private final RestClient http;
    private final Duration warmUpLimit;

    /**
     * @param instances may be empty, and then the key is of no use
     * @param warmUpLimit for each instance; the request that is under way when it is over is still waited for
     */
    HttpStorefronts(List<SiteAddress> instances, String key, RestClient http, Duration warmUpLimit) {
        this.instances = List.copyOf(instances);
        this.key = key;
        this.http = http;
        this.warmUpLimit = warmUpLimit;
    }

    @Override
    public boolean configured() {
        return !instances.isEmpty();
    }

    @Override
    public void revalidate(List<String> tags) {
        List<String> failures = new ArrayList<>();
        for (SiteAddress instance : instances) {
            String outcome = revalidate(instance, tags);
            if (!outcome.isEmpty()) {
                failures.add(instance + ": " + outcome);
            }
        }
        if (!failures.isEmpty()) {
            throw new IllegalStateException(failures.size() + " of " + instances.size()
                    + " storefronts did not confirm the revalidation: " + String.join("; ", failures));
        }
    }

    /** @return what went wrong, empty when nothing did */
    private String revalidate(SiteAddress instance, List<String> tags) {
        try {
            Integer status = http.post()
                    .uri(instance.revalidation())
                    .header(KEY_HEADER, key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("tags", tags))
                    .exchange((request, response) -> OutgoingHttp.status(response));
            return status != null && status == REVALIDATED ? "" : "status " + status;
        } catch (RestClientException e) {
            return OutgoingHttp.reason(e);
        }
    }

    @Override
    public void warmUp(List<PagePath> pages) {
        instances.forEach(instance -> warmUp(instance, pages));
    }

    private void warmUp(SiteAddress instance, List<PagePath> pages) {
        long start = System.nanoTime();
        int asked = 0;
        int warm = 0;
        int failuresInARow = 0;
        String reason = "";
        for (PagePath page : pages) {
            if (System.nanoTime() - start >= warmUpLimit.toNanos()) {
                reason = reason.isEmpty() ? "oks.delivery.warm-up-limit of " + warmUpLimit + " is over" : reason;
                break;
            }
            asked++;
            String failure = "";
            boolean serverFailed;
            try {
                int status = Objects.requireNonNull(http.get()
                        .uri(instance.page(page))
                        .exchange((request, response) -> OutgoingHttp.status(response)));
                serverFailed = status >= SERVER_ERROR;
                if (WARM.contains(status)) {
                    warm++;
                } else {
                    failure = "status " + status;
                }
            } catch (RestClientException e) {
                serverFailed = true;
                failure = OutgoingHttp.reason(e);
            }
            if (reason.isEmpty() && !failure.isEmpty()) {
                reason = page + ": " + failure;
            }
            failuresInARow = serverFailed ? failuresInARow + 1 : 0;
            if (failuresInARow == MAX_FAILURES) {
                break;
            }
        }
        if (warm < pages.size()) {
            log.warn(
                    "{} of {} pages were not warmed up on {}, and {} of them were not requested; their next visitors wait"
                            + " for them. First reason: {}",
                    pages.size() - warm,
                    pages.size(),
                    instance,
                    pages.size() - asked,
                    reason);
        }
    }
}
