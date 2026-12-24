package vn.oks.media;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AliasFor;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.ApplicationModuleTest.BootstrapMode;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import vn.oks.TestcontainersConfiguration;

/**
 * The media module on the migrated schema, as the app role, at a time the test sets. The queue is one for the whole database:
 * empty it with {@link MediaTestData#clear} in a {@code @BeforeEach} method.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
// Platform is named for the clock, which the module uses through a type of the JDK.
@ApplicationModuleTest(mode = BootstrapMode.DIRECT_DEPENDENCIES, extraIncludes = "platform")
@ActiveProfiles
@TestPropertySource(properties = "oks.media.public-base-url=https://pictures.example/shop")
@Import({TestcontainersConfiguration.class, SettableClock.class, MediaTestData.class})
public @interface MediaStorageTest {

    /** What only a worker does is not there in the api. No job server runs in either. */
    @AliasFor(annotation = ActiveProfiles.class, attribute = "profiles")
    String[] roles() default "api";
}
