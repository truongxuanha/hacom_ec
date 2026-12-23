package vn.oks.identity.adapter.in.web.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;

/**
 * {@code @PreAuthorize} must hold wherever a service is called, a web server or not: the check that silently does not
 * happen is worse than one that refuses.
 */
class MethodSecurityConfigurationTests {

    @Test
    void checkIsOnWithoutAWebApplication() {
        new ApplicationContextRunner()
                .withUserConfiguration(MethodSecurityConfiguration.class, Guarded.class)
                .run(context -> assertThatThrownBy(
                                () -> context.getBean(Service.class).act())
                        .isInstanceOf(AuthenticationCredentialsNotFoundException.class));
    }

    @Test
    void theServiceIsOpenWithoutTheConfiguration() {
        new ApplicationContextRunner().withUserConfiguration(Guarded.class).run(context -> {
            context.getBean(Service.class).act();
            assertThat(context).hasNotFailed();
        });
    }

    static class Service {
        @PreAuthorize("hasAuthority('catalog:write')")
        void act() {}
    }

    @Configuration(proxyBeanMethods = false)
    static class Guarded {
        @Bean
        Service service() {
            return new Service();
        }
    }
}
