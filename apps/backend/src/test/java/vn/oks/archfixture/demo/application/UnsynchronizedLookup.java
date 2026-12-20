package vn.oks.archfixture.demo.application;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;

/** Violates the cache fill rule, once with each annotation that can fill a cache. */
public class UnsynchronizedLookup {

    @Cacheable("fixture")
    public String plain(String id) {
        return id;
    }

    @Caching(cacheable = @Cacheable("fixture"))
    public String composite(String id) {
        return id;
    }
}
