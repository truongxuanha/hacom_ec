package vn.oks.identity.adapter.out.persistence;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.jooq.test.autoconfigure.JooqTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import vn.oks.TestcontainersConfiguration;
import vn.oks.platform.observability.TraceIds;

/**
 * A jOOQ slice with the identity persistence adapters on the migrated schema. Each test runs in a transaction that is
 * rolled back.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@JooqTest
@ActiveProfiles("api")
// The slice does not bring Flyway: without it these tests would only pass after another one had migrated the database.
@ImportAutoConfiguration({FlywayAutoConfiguration.class, JacksonAutoConfiguration.class})
@Import({
    TestcontainersConfiguration.class,
    JooqUserRepository.class,
    JooqUserQueries.class,
    JooqAuditRecorder.class,
    TraceIds.class,
    IdentityPersistenceTest.FixedClock.class
})
@interface IdentityPersistenceTest {

    Instant NOW = Instant.parse("2026-12-20T03:04:05.123456Z");

    @TestConfiguration(proxyBeanMethods = false)
    class FixedClock {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
