package vn.oks.platform.cache;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.RedisConnectionFactory;

@Configuration(proxyBeanMethods = false)
@EnableCaching
@EnableConfigurationProperties(CacheProperties.class)
class CacheConfiguration {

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
