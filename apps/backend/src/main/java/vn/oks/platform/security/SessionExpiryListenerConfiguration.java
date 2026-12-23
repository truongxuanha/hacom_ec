package vn.oks.platform.security;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Spring Session's indexed repository has its listener container start with the context, which fails when Valkey does
 * not answer. The container is kept from starting on its own and {@link SessionExpiryListenerStarter} starts it, from a
 * thread of its own, when Valkey answers.
 */
@Configuration(proxyBeanMethods = false)
class SessionExpiryListenerConfiguration {

    /** The name Spring Session gives the container of its indexed repository. */
    private static final String CONTAINER = "springSessionRedisMessageListenerContainer";

    @Bean
    static BeanPostProcessor sessionExpiryListenerStartsLaterPostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (CONTAINER.equals(beanName) && bean instanceof RedisMessageListenerContainer container) {
                    container.setAutoStartup(false);
                }
                return bean;
            }
        };
    }

    @Bean
    SessionExpiryListenerStarter sessionExpiryListenerStarter(
            @Qualifier(CONTAINER) ObjectProvider<RedisMessageListenerContainer> container,
            ObjectProvider<StringRedisTemplate> redis) {
        return new SessionExpiryListenerStarter(container, redis);
    }
}
