package vn.oks.catalog;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.ApplicationModuleTest.BootstrapMode;
import org.springframework.test.context.ActiveProfiles;
import vn.oks.TestcontainersConfiguration;

/**
 * The catalog module on the migrated schema, as the app role. One instance of the class runs all of its tests, so they make
 * their data in a {@code @BeforeEach} method.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
// Named, because the module uses them through types of others: platform for the clock and the JSON form of money,
// identity for the audit trail.
@ApplicationModuleTest(
        mode = BootstrapMode.DIRECT_DEPENDENCIES,
        extraIncludes = {"platform", "identity"})
@ActiveProfiles("api")
@Import({TestcontainersConfiguration.class, CatalogTestData.class, StatementCounter.class})
public @interface CatalogStorageTest {}
