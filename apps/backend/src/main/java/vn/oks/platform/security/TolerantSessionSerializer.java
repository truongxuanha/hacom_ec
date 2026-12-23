package vn.oks.platform.security;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.redis.serializer.JdkSerializationRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.SerializationException;

/**
 * Reads what a session holds, and takes what it cannot read for nothing at all.
 * <p>
 * A session is stored as serialized Java objects, so a change to a class in it (ours, or Spring Security's) leaves the
 * sessions that were stored before the change unreadable. Left to fail, such a session fails every request that carries
 * its cookie until the session expires, and the browser cannot get rid of the cookie: it is not readable by scripts. As
 * nothing, the session has no sign-in in it, and the person signs in again.
 */
final class TolerantSessionSerializer implements RedisSerializer<Object> {

    private static final Logger log = LoggerFactory.getLogger(TolerantSessionSerializer.class);

    private final RedisSerializer<Object> delegate;

    TolerantSessionSerializer(@Nullable ClassLoader classLoader) {
        this.delegate = new JdkSerializationRedisSerializer(classLoader);
    }

    @Override
    public byte[] serialize(@Nullable Object value) {
        return delegate.serialize(value);
    }

    @Override
    public @Nullable Object deserialize(byte @Nullable [] bytes) {
        try {
            return delegate.deserialize(bytes);
        } catch (SerializationException e) {
            // Without the stack trace: every request of the person logs this until they sign in again.
            log.warn(
                    "A stored session value cannot be read and is ignored: {}",
                    NestedExceptionUtils.getMostSpecificCause(e));
            return null;
        }
    }
}
