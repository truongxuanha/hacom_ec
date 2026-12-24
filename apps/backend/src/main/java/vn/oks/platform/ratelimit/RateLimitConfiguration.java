package vn.oks.platform.ratelimit;

import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.github.bucket4j.redis.lettuce.cas.LettuceBasedProxyManager;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.TimeoutOptions;
import io.lettuce.core.resource.ClientResources;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import vn.oks.platform.web.ProblemResponses;
import vn.oks.shared.runtime.Roles;

/**
 * The rate limit filter and its own Valkey client. Own, because Bucket4j drives Lettuce directly, and because the limiter
 * must decide quickly: it runs before the request is handled.
 */
@Configuration(proxyBeanMethods = false)
// The migrate role serves no requests and has no Valkey.
@ConditionalOnWebApplication(type = Type.SERVLET)
@EnableConfigurationProperties(RateLimitProperties.class)
class RateLimitConfiguration {

    private static final Logger log = LoggerFactory.getLogger(RateLimitConfiguration.class);

    private static final Profiles PRODUCTION_API = Profiles.of("prod & " + Roles.API);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(1);
    private static final Duration COMMAND_TIMEOUT = Duration.ofMillis(500);

    /** How long an untouched bucket is kept after it has filled up again. */
    private static final Duration KEEP_AFTER_REFILL = Duration.ofMinutes(15);

    /** Creating the client connects to nothing. */
    @Bean(destroyMethod = "shutdown")
    RedisClient rateLimitRedisClient(@Value("${spring.data.redis.url}") String url, ClientResources resources) {
        RedisURI uri = RedisURI.create(url);
        uri.setTimeout(CONNECT_TIMEOUT);
        RedisClient client = RedisClient.create(resources, uri);
        client.setOptions(ClientOptions.builder()
                // While the connection is down, fail at once instead of queueing until it is back.
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .socketOptions(
                        SocketOptions.builder().connectTimeout(CONNECT_TIMEOUT).build())
                // A server that stops answering: without this, a command waits as long as the timeout of the URI.
                .timeoutOptions(TimeoutOptions.enabled(COMMAND_TIMEOUT))
                .build());
        return client;
    }

    /** Lazy, because building it connects. */
    @Bean
    @Lazy
    LettuceBasedProxyManager<byte[]> rateLimitProxyManager(RedisClient rateLimitRedisClient) {
        return Bucket4jLettuce.casBasedBuilder(rateLimitRedisClient)
                .expirationAfterWrite(
                        ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(KEEP_AFTER_REFILL))
                .build();
    }

    @Bean
    FilterRegistrationBean<RateLimitFilter> rateLimitFilter(
            RateLimitProperties properties,
            ObjectProvider<LettuceBasedProxyManager<byte[]>> proxyManager,
            ProblemResponses problems,
            MeterRegistry meters,
            Environment environment) {
        if (!properties.limiting()) {
            log.warn("Rate limiting is switched off (oks.platform.rate-limit.enabled=false): no request is counted or"
                    + " refused, login attempts included");
        }
        if (properties.internalKey().isEmpty() && environment.acceptsProfiles(PRODUCTION_API)) {
            log.warn("oks.platform.rate-limit.internal-key (OKS_INTERNAL_KEY) is not set: the storefront reads for all"
                    + " visitors from one address and will be refused by the limit for public reads");
        }
        FilterRegistrationBean<RateLimitFilter> registration = new FilterRegistrationBean<>(new RateLimitFilter(
                properties.limiting(),
                new RateLimitRoutes(properties.groups()),
                new TrustedCaller(properties.internalKey()),
                new RateLimitBuckets(proxyManager::getObject),
                problems,
                meters));
        // Right inside the security chain: refused requests never get here, and the logged-in user is known.
        registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER + 1);
        return registration;
    }
}
