package vn.oks.platform.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.util.ClassUtils;

/** Spring Session takes the serializer of what it stores from the bean of this name. */
@Configuration(proxyBeanMethods = false)
class SessionSerializationConfiguration {

    @Bean
    RedisSerializer<Object> springSessionDefaultRedisSerializer() {
        return new TolerantSessionSerializer(ClassUtils.getDefaultClassLoader());
    }
}
