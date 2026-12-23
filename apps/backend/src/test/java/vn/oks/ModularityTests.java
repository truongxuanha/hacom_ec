package vn.oks;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/**
 * Fails the build when a module depends on another module's internals or modules form a cycle.
 */
class ModularityTests {

    private final ApplicationModules modules = ApplicationModules.of(OksApplication.class);

    @Test
    void verifiesModuleStructure() {
        modules.verify();
    }

    @Test
    void detectsPlatformModule() {
        assertThat(modules.getModuleByName("platform")).isPresent();
    }

    @Test
    void ignoresTestClasses() {
        // Test sources add packages under vn.oks: the architecture fixtures (which break the rules on purpose) and test
        // support.
        // Modulith must not treat them as modules, or the fixtures would be verified like production code.
        assertThat(modules.getModuleByName("archfixture")).isEmpty();
        assertThat(modules.getModuleByName("testsupport")).isEmpty();
    }

    @Test
    void writesModuleDocumentation() {
        // Writes module diagrams to target/spring-modulith-docs for review.
        new Documenter(modules).writeDocumentation();
    }
}
