package vn.oks.delivery.adapter.out.http;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.oks.delivery.application.port.out.Storefronts;
import vn.oks.platform.http.OutgoingHttp;

/** The instances of the Next.js application, each at its own address. */
final class HttpStorefronts implements Storefronts {

    private static final String KEY_HEADER = "X-OKS-Revalidate-Key";
    private static final int REVALIDATED = 204;

    /** The page, the redirect of a former slug, and the page that is gone: each is rendered and cached. */
    private static final Set<Integer> WARM = Set.of(200, 308, 404);

    /** Unanswered requests in a row after which an instance is left alone: every further one would take the full timeout. */
    private static final int MAX_UNANSWERED = 3;

    private static final Logger log = LoggerFactory.getLogger(HttpStorefronts.class);

    private final List<SiteAddress> instances;
    private final String key;
    private final RestClient http;

    /** @param instances may be empty, and then the key is of no use */
    HttpStorefronts(List<SiteAddress> instances, String key, RestClient http) {
        this.instances = List.copyOf(instances);
        this.key = key;
        this.http = http;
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
    public void warmUp(List<String> slugs) {
        instances.forEach(instance -> warmUp(instance, slugs));
    }

    private void warmUp(SiteAddress instance, List<String> slugs) {
        int warm = 0;
        int unanswered = 0;
        String firstFailure = "";
        for (String slug : slugs) {
            String failure = "";
            try {
                Integer status = http.get()
                        .uri(instance.page(slug))
                        .exchange((request, response) -> OutgoingHttp.status(response));
                unanswered = 0;
                if (status != null && WARM.contains(status)) {
                    warm++;
                } else {
                    failure = "status " + status;
                }
            } catch (RestClientException e) {
                unanswered++;
                failure = OutgoingHttp.reason(e);
            }
            if (firstFailure.isEmpty() && !failure.isEmpty()) {
                firstFailure = "/" + slug + ": " + failure;
            }
            if (unanswered == MAX_UNANSWERED) {
                break;
            }
        }
        if (warm < slugs.size()) {
            log.warn(
                    "{} of {} pages were not warmed up on {}; their next visitors wait for them. First: {}",
                    slugs.size() - warm,
                    slugs.size(),
                    instance,
                    firstFailure);
        }
    }
}
