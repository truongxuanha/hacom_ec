package vn.oks.platform.cache;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * The text a key has in both levels and in invalidation messages: the same in every process and after a restart, and
 * different for different keys.
 * <p>
 * A string is its own text. A key made of parts (several arguments, a record, a collection, a map, an array) is written
 * part by part: scalars quoted, and the elements of sets and maps in the order of their texts, since their own order may
 * differ between processes. Anything else is its {@code toString}, or its name for an enum.
 */
final class CacheKeys {

    /** Starts the text of a key made of parts, so that no string passes for one. */
    private static final char PARTS = '\u0001';

    private CacheKeys() {}

    static String text(Object key) {
        if (key instanceof Record
                || key instanceof Collection<?>
                || key instanceof Map<?, ?>
                || key.getClass().isArray()) {
            return PARTS + part(key);
        }
        String text = scalar(key);
        // A string that starts like a key made of parts is marked as not being one.
        return !text.isEmpty() && text.charAt(0) == PARTS ? PARTS + "s" + text : text;
    }

    private static String part(@Nullable Object value) {
        if (value == null) {
            return "~";
        }
        if (value instanceof Map<?, ?> map) {
            return map.entrySet().stream()
                    .map(entry -> part(entry.getKey()) + "=" + part(entry.getValue()))
                    .sorted()
                    .collect(Collectors.joining(",", "(", ")"));
        }
        if (value instanceof Set<?> set) {
            return set.stream().map(CacheKeys::part).sorted().collect(Collectors.joining(",", "{", "}"));
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream().map(CacheKeys::part).collect(Collectors.joining(",", "[", "]"));
        }
        if (value.getClass().isArray()) {
            return IntStream.range(0, Array.getLength(value))
                    .mapToObj(index -> part(Array.get(value, index)))
                    .collect(Collectors.joining(",", "[", "]"));
        }
        if (value instanceof Record record) {
            return Stream.of(record.getClass().getRecordComponents())
                    .map(component -> part(componentOf(record, component)))
                    .collect(Collectors.joining(",", "@" + record.getClass().getName() + "(", ")"));
        }
        return '"' + scalar(value).replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    private static @Nullable Object componentOf(Record record, RecordComponent component) {
        Method accessor = component.getAccessor();
        try {
            // The record may be private to the class that declares it.
            accessor.setAccessible(true);
            return accessor.invoke(record);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A key without a text of its own would differ between processes, and between restarts. */
    private static String scalar(Object key) {
        if (key instanceof String text) {
            return text;
        }
        // Not toString, which an enum may override with a label that two constants share.
        if (key instanceof Enum<?> constant) {
            return constant.name();
        }
        try {
            if (key.getClass().getMethod("toString").getDeclaringClass() == Object.class) {
                throw new IllegalArgumentException("Cache key of type "
                        + key.getClass().getName() + " has no toString of its own: give the cache an explicit key");
            }
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
        return key.toString();
    }
}
