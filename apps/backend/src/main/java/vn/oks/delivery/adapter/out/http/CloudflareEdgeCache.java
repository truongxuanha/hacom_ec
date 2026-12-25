package vn.oks.delivery.adapter.out.http;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.delivery.application.PagePath;
import vn.oks.delivery.application.port.out.EdgeCache;
import vn.oks.platform.http.OutgoingHttp;

/**
 * Purges by URL.
 *
 * @see <a href="https://developers.cloudflare.com/api/resources/cache/methods/purge/">the request and its answer</a>
 * @see <a href="https://developers.cloudflare.com/cache/how-to/purge-cache/">the limits of each plan</a>
 */
final class CloudflareEdgeCache implements EdgeCache {

    /** Of every plan below Enterprise. */
    private static final int MAX_URLS = 100;

    private static final int OK = 200;

    private final URI endpoint;
    private final String token;
    private final SiteAddress site;
    private final RestClient http;
    private final JsonMapper json;

    /** @param site what visitors have in their address bar: a page is cached under its full URL */
    CloudflareEdgeCache(URI api, String zoneId, String token, SiteAddress site, RestClient http, JsonMapper json) {
        this.endpoint = UriComponentsBuilder.fromUri(api)
                .pathSegment("zones", zoneId, "purge_cache")
                .build()
                .encode()
                .toUri();
        this.token = token;
        this.site = site;
        this.http = http;
        this.json = json;
    }

    @Override
    public void purge(List<PagePath> pages) {
        for (int from = 0; from < pages.size(); from += MAX_URLS) {
            purgeUrls(pages.subList(from, Math.min(from + MAX_URLS, pages.size())).stream()
                    .map(page -> site.page(page).toString())
                    .toList());
        }
    }

    private void purgeUrls(List<String> urls) {
        String refusal;
        try {
            refusal = http.post()
                    .uri(endpoint)
                    .headers(headers -> headers.setBearerAuth(token))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("files", urls))
                    .exchange((request, response) -> refusal(response));
        } catch (RestClientException e) {
            refusal = OutgoingHttp.reason(e);
        }
        if (refusal == null || !refusal.isEmpty()) {
            throw new IllegalStateException(
                    "Cloudflare did not confirm the purge of " + urls.size() + " pages: " + refusal);
        }
    }

    /** @return empty for a success, which takes both the status and the flag in the body */
    private String refusal(ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        JsonNode answer;
        try {
            answer = json.readTree(response.getBody().readAllBytes());
        } catch (JacksonException e) {
            return "status " + status + " without a JSON body";
        }
        JsonNode success = answer.path("success");
        if (status == OK && success.isBoolean() && success.booleanValue()) {
            return "";
        }
        // The codes alone: a message may repeat what was sent.
        List<Integer> codes = new ArrayList<>();
        for (JsonNode error : answer.path("errors")) {
            if (error.path("code").isInt()) {
                codes.add(error.path("code").intValue());
            }
        }
        return "status " + status + ", error codes " + codes;
    }
}
