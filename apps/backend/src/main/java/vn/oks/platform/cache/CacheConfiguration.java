package vn.oks.platform.cache;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.Arrays;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.KeyGenerator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.RedisConnectionFactory;

@Configuration(proxyBeanMethods = false)
@EnableCaching
@EnableConfigurationProperties(CacheProperties.class)
class CacheConfiguration implements CachingConfigurer {

    /**
     * Spring's default joins the texts of several arguments with commas, which different arguments can share; a list is
     * written part by part, and is also what {@code key = "{#a, #b}"} gives.
     */
    @Override
    public KeyGenerator keyGenerator() {
        return (target, method, params) -> {
            Object only = params.length == 1 ? params[0] : null;
            return only != null ? only : Arrays.asList(params);
        };
    }

    /** Creating it connects to nothing. */
    @Bean
    @Primary
    TwoLevelCacheManager cacheManager(
            CacheProperties properties, RedisConnectionFactory connectionFactory, MeterRegistry meters) {
        return new TwoLevelCacheManager(properties, connectionFactory, meters);
    }

    /** Api and worker run a web server; the migrate role does not, and has no Valkey either. */
    @Bean
    @ConditionalOnWebApplication(type = Type.SERVLET)
    CacheInvalidationListener cacheInvalidationListener(
            RedisConnectionFactory connectionFactory, TwoLevelCacheManager cacheManager) {
        return new CacheInvalidationListener(connectionFactory, cacheManager);
    }
}
