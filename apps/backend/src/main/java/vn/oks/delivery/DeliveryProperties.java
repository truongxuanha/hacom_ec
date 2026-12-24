package vn.oks.delivery;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import vn.oks.platform.security.Secrets;

/**
 * Settings of the delivery module ({@code oks.delivery.*}), as they were given. Only the worker reads them. It checks them
 * where it uses them and not by constraints here: Spring Boot prints a property that breaks one, with its value.
 *
 * @param storefrontOrigins one address per storefront instance, as the worker reaches it. All of them, because each has a
 *     cache of its own
 * @param revalidateKey what the storefront asks for before it drops anything from its cache
 * @param publicBaseUrl the address visitors use, under which Cloudflare has cached the pages
 * @param connectTimeout for the storefront and Cloudflare
 * @param readTimeout for a whole answer of the storefront or Cloudflare
 * @param warmUpLimit how long one instance is asked for pages in one job; none is started after that
 */
@ConfigurationProperties("oks.delivery")
public record DeliveryProperties(
        @DefaultValue List<String> storefrontOrigins,
        @DefaultValue("") String revalidateKey,
        @DefaultValue("") String publicBaseUrl,
        @DefaultValue Cloudflare cloudflare,
        @DefaultValue("2s") Duration connectTimeout,
        @DefaultValue("10s") Duration readTimeout,
        @DefaultValue("30s") Duration warmUpLimit) {

    /**
     * Without a zone and a token nothing is purged.
     *
     * @param apiUrl changed by tests only
     */
    public record Cloudflare(
            @DefaultValue("") String zoneId,
            @DefaultValue("") String apiToken,

            @DefaultValue("https://api.cloudflare.com/client/v4")
            URI apiUrl) {

        /** Without the token: this ends up in logs and diagnostics. */
        @Override
        public String toString() {
            return "Cloudflare[zoneId=" + Secrets.masked(zoneId) + ", apiToken=" + Secrets.masked(apiToken) + "]";
        }
    }

    /** Without the key, and without addresses, which may hold a password when they are wrong. */
    @Override
    public String toString() {
        return "DeliveryProperties[storefrontOrigins=" + storefrontOrigins.size() + ", revalidateKey="
                + Secrets.masked(revalidateKey) + ", publicBaseUrl=" + Secrets.masked(publicBaseUrl) + ", cloudflare="
                + cloudflare
                + ", connectTimeout=" + connectTimeout + ", readTimeout=" + readTimeout + ", warmUpLimit="
                + warmUpLimit + "]";
    }
}
