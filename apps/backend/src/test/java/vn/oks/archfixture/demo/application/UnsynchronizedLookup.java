package vn.oks.archfixture.demo.application;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;

/** Violates the cache annotation rule in each way there is. */
public class UnsynchronizedLookup {

    @Cacheable("fixture")
    public String plain(String id) {
        return id;
    }

    @Caching(cacheable = @Cacheable("fixture"))
    public String composite(String id) {
        return id;
    }

    @CachePut("fixture")
    public String written(String id) {
        return id;
    }

    @Caching(put = @CachePut("fixture"))
    public String writtenByComposite(String id) {
        return id;
    }

    @CachedLookup
    public String throughMetaAnnotation(String id) {
        return id;
    }

    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @Cacheable(cacheNames = "fixture", sync = true)
    public @interface CachedLookup {}
}
