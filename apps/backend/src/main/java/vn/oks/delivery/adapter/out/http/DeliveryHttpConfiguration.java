package vn.oks.delivery.adapter.out.http;

import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.delivery.DeliveryProperties;
import vn.oks.delivery.DeliveryProperties.Cloudflare;
import vn.oks.delivery.application.port.out.EdgeCache;
import vn.oks.delivery.application.port.out.Storefronts;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Reads the settings of the worker. One that cannot work stops the start: later it would only show as jobs that fail, and as
 * pages that stay old. Messages name the property and never show its value.
 */
@Configuration(proxyBeanMethods = false)
@WorkerRole
@EnableConfigurationProperties(DeliveryProperties.class)
class DeliveryHttpConfiguration {

    private static final String ORIGINS = "oks.delivery.storefront-origins (OKS_STOREFRONT_ORIGINS)";
    private static final String KEY = "oks.delivery.revalidate-key (OKS_REVALIDATE_KEY)";
    private static final String BASE_URL = "oks.delivery.public-base-url (OKS_PUBLIC_BASE_URL)";
    private static final String ZONE = "oks.delivery.cloudflare.zone-id (CLOUDFLARE_ZONE_ID)";
    private static final String TOKEN = "oks.delivery.cloudflare.api-token (CLOUDFLARE_API_TOKEN)";

    /** Visible ASCII: a header would not carry anything else unchanged, and the Java client quotes it in its error. */
    private static final Pattern USABLE_KEY = Pattern.compile("[!-~]{32,}");

    private static final Pattern USABLE_TOKEN = Pattern.compile("[!-~]+");
    private static final Pattern ZONE_ID = Pattern.compile("[0-9a-f]{32}");

    @Bean
    Storefronts storefronts(DeliveryProperties properties, Environment environment) {
        List<SiteAddress> instances = properties.storefrontOrigins().stream()
                .map(String::strip)
                .filter(Predicate.not(String::isEmpty))
                .map(origin -> SiteAddress.parse(origin, "Each address in " + ORIGINS))
                .distinct()
                .toList();
        String key = properties.revalidateKey();
        boolean prod = environment.acceptsProfiles(Profiles.of("prod"));
        require(!prod || !instances.isEmpty(), ORIGINS + " must be set in prod");
        require(instances.isEmpty() || !key.isEmpty(), KEY + " must be set when there is a storefront");
        require(
                key.isEmpty() || USABLE_KEY.matcher(key).matches(),
                KEY + " must have at least 32 characters, all of them visible ASCII without spaces");
        return new HttpStorefronts(instances, key, client(properties));
    }

    @Bean
    EdgeCache edgeCache(DeliveryProperties properties, JsonMapper json) {
        Cloudflare cloudflare = properties.cloudflare();
        String zone = cloudflare.zoneId().strip();
        String token = cloudflare.apiToken();
        if (zone.isEmpty() && token.isEmpty()) {
            return new NoEdgeCache();
        }
        require(!zone.isEmpty(), ZONE + " must be set together with " + TOKEN);
        require(!token.isEmpty(), TOKEN + " must be set together with " + ZONE);
        require(ZONE_ID.matcher(zone).matches(), ZONE + " must have 32 characters 0-9 and a-f");
        require(USABLE_TOKEN.matcher(token).matches(), TOKEN + " must be visible ASCII without spaces");
        // An empty address is refused here as well.
        SiteAddress site = SiteAddress.parse(properties.publicBaseUrl().strip(), "With Cloudflare, " + BASE_URL);
        return new CloudflareEdgeCache(cloudflare.apiUrl(), zone, token, site, client(properties), json);
    }

    private static RestClient client(DeliveryProperties properties) {
        return Outgoing.client(properties.connectTimeout(), properties.readTimeout());
    }

    private static void require(boolean satisfied, String message) {
        if (!satisfied) {
            throw new IllegalArgumentException(message);
        }
    }
}
