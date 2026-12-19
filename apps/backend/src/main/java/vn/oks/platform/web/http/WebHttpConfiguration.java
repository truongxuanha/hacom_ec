package vn.oks.platform.web.http;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Plugs {@link IfMatch} parameters and the default cache headers into Spring MVC. */
@Configuration(proxyBeanMethods = false)
class WebHttpConfiguration implements WebMvcConfigurer {

    private final CacheControlInterceptor cacheControl;

    WebHttpConfiguration(CacheControlInterceptor cacheControl) {
        this.cacheControl = cacheControl;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new IfMatchArgumentResolver());
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(cacheControl)
                .addPathPatterns("/api/v1/**")
                .excludePathPatterns(PrivateNoStoreFilter.PATHS);
    }
}
