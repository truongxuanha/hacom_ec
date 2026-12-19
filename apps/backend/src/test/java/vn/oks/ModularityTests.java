package vn.oks;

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
    void writesModuleDocumentation() {
        // Writes module diagrams to target/spring-modulith-docs for review.
        new Documenter(modules).writeDocumentation();
    }
}
