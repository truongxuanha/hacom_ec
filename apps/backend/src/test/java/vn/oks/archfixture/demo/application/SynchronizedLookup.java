package vn.oks.archfixture.demo.application;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;

/** Complies with the cache fill rule. */
public class SynchronizedLookup {

    @Cacheable(cacheNames = "fixture", sync = true)
    public String find(String id) {
        return id;
    }

    @Caching(evict = @CacheEvict("fixture"))
    public void forget(String id) {}
}
