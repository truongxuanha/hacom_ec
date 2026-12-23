package vn.oks.platform.persistence;

import org.flywaydb.core.Flyway;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.oks.platform.persistence.OksFlywayProperties.Mode;

/**
 * Chooses what Spring Boot's Flyway integration does at startup.
 * <p>
 * Production runs {@code migrate} as its own one-off role with the migrator DB user; api and worker only
 * {@code validate}, so an instance started against an older schema stops immediately instead of failing on
 * the first query.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OksFlywayProperties.class)
class FlywayModeConfiguration {

    @Bean
    FlywayMigrationStrategy flywayMigrationStrategy(OksFlywayProperties properties) {
        return strategyFor(properties.mode());
    }

    static FlywayMigrationStrategy strategyFor(Mode mode) {
        return switch (mode) {
            case MIGRATE -> Flyway::migrate;
            case VALIDATE -> Flyway::validate;
        };
    }
}
