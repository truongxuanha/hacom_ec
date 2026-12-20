/**
 * Two-level cache: Caffeine inside each process, in front of Valkey, which every process shares. Modules use Spring's
 * cache annotations; the {@code CacheManager} behind them is this package's. Lifetimes are set per cache under
 * {@code oks.platform.cache.<name>}: {@code l1-ttl} (30s), {@code l1-max-size} (10000), {@code l2-ttl} (10m).
 * <p>
 * Rules for callers:
 * <ul>
 * <li>{@code @Cacheable} always sets {@code sync = true} (checked by the architecture tests).</li>
 * <li>Only public data: what is cached is served to whoever asks for the key.</li>
 * <li>Every write evicts what it changed; an entry otherwise lives as long as its TTL.</li>
 * <li>A cache fills from reads outside a transaction or in a read-only one. Inside a writing transaction a miss is loaded
 * but not kept.</li>
 * <li>Cached objects are shared between callers: do not change them.</li>
 * <li>Values travel as JSON with their class names; allowed are types of {@code vn.oks}, {@code java.time} and
 * {@code java.math}, strings, boxed primitives, and of {@code java.util} collections, maps, {@code UUID}, {@code Date},
 * {@code Currency} and {@code Locale}. Anything else is read as a miss. Spring unwraps a returned {@code Optional}; do
 * not put one into a cache yourself.</li>
 * <li>When the shape of a cached type changes incompatibly, rename the cache: old and new instances of a rolling deploy
 * would otherwise read each other's entries.</li>
 * <li>Give a method with several parameters an explicit key: the default one is their texts joined by commas.</li>
 * </ul>
 */
@NullMarked
@NamedInterface("cache")
package vn.oks.platform.cache;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.NamedInterface;
