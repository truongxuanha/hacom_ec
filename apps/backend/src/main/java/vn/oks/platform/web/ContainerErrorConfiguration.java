package vn.oks.platform.web;

import org.apache.catalina.Container;
import org.apache.catalina.core.StandardHost;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

/** Puts {@link ProblemErrorReportValve} into Tomcat. */
@Configuration(proxyBeanMethods = false)
class ContainerErrorConfiguration {

    /**
     * Runs after Spring Boot's own customizer, which adds a plain {@code ErrorReportValve}: the valve added last is the
     * first to see an error. Naming it as the host's report valve also keeps Tomcat from adding another one after it.
     */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> problemErrorReportValveCustomizer(
            ProblemResponses problems) {
        return factory -> factory.addContextCustomizers(context -> {
            Container host = context.getParent();
            host.getPipeline().addValve(new ProblemErrorReportValve(problems));
            if (host instanceof StandardHost standardHost) {
                standardHost.setErrorReportValveClass(ProblemErrorReportValve.class.getName());
            }
        });
    }
}
