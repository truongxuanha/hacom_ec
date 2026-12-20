/**
 * Two-level cache: Caffeine inside each process, in front of Valkey, which every process shares. Modules use Spring's
 * cache annotations; the {@code CacheManager} behind them is this package's. Lifetimes are set per cache under
 * {@code oks.platform.cache.<name>}: {@code l1-ttl} (30s), {@code l1-max-size} (10000), {@code l2-ttl} (10m).
 * <p>
 * Rules for callers:
 * <ul>
 * <li>A cache is filled by {@code @Cacheable(sync = true)} and emptied by eviction: no {@code sync = false}, no
 * {@code @CachePut}, no cache annotation of one's own (checked by the architecture tests).</li>
 * <li>A loader reads the database, not another cache: a value put together from cached ones can be older than the write
 * that evicted it.</li>
 * <li>Only public data: what is cached is served to whoever asks for the key.</li>
 * <li>Every write evicts what it changed; an entry otherwise lives as long as its TTL.</li>
 * <li>A cache fills from reads outside a transaction or in a read-only one. Inside a writing transaction a miss is loaded
 * but not kept.</li>
 * <li>Cached objects are shared between callers: do not change them.</li>
 * <li>Values travel as JSON with their class names; allowed are types of {@code vn.oks}, {@code java.time} and
 * {@code java.math}, strings, boxed primitives, and of {@code java.util} collections, maps, {@code UUID}, {@code Date},
 * {@code Currency} and {@code Locale}. Anything else is read as a miss. Spring unwraps a returned {@code Optional}; do
 * not put one into a cache yourself.</li>
 * <li>A value that does not read back equal to itself stays in the process that loaded it, counted in
 * {@code oks.cache.errors} (operation {@code round-trip}). So give cached types value equality (records), keep arrays
 * out of them, and wrap a map whose keys are not strings in a record, whose declared type says how to read them. What
 * equality ignores, such as the comparator of a sorted set, is not carried.</li>
 * <li>When the shape of a cached type changes incompatibly, rename the cache: old and new instances of a rolling deploy
 * would otherwise read each other's entries.</li>
 * <li>A key is a string, a value with a {@code toString} of its own that tells different keys apart, or parts: several
 * arguments, a record, a collection, a map. Methods that share a cache name have to mean the same thing by a key: a
 * list argument and several arguments with the same elements give the same one.</li>
 * </ul>
 */
@NullMarked
@NamedInterface("cache")
package vn.oks.platform.cache;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.NamedInterface;
