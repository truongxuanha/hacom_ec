package vn.oks.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.ApplicationModuleTest.BootstrapMode;
import org.springframework.test.context.ActiveProfiles;
import vn.oks.TestcontainersConfiguration;

/** The module stands on {@code shared} and {@code platform} alone: it needs no other module to start. */
// Platform is named: identity uses what it provides (the clock, the problem responses, the rate limit) through beans of
// types it does not name, which the module analysis does not count as a dependency.
@ApplicationModuleTest(mode = BootstrapMode.DIRECT_DEPENDENCIES, extraIncludes = "platform")
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class IdentityModuleTests {

    @Autowired
    private ApplicationContext context;

    @Test
    void moduleBootstrapsWithDirectDependenciesOnly() {
        assertThat(context.getBean(IdentityApi.class)).isNotNull();
    }
}
