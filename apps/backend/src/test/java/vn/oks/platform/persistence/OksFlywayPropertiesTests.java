package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import vn.oks.platform.persistence.OksFlywayProperties.Mode;

/**
 * The Flyway mode must default to the safe option and bind from the lower-case values used in YAML.
 */
class OksFlywayPropertiesTests {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(FlywayModeConfiguration.class);

    @Test
    void defaultsToValidate() {
        contextRunner.run(context -> {
            assertThat(context.getBean(OksFlywayProperties.class).mode()).isEqualTo(Mode.VALIDATE);
            assertThat(context).hasSingleBean(FlywayMigrationStrategy.class);
        });
    }

    @Test
    void bindsLowerCaseModeFromProperties() {
        contextRunner
                .withPropertyValues("oks.platform.flyway.mode=migrate")
                .run(context -> assertThat(
                                context.getBean(OksFlywayProperties.class).mode())
                        .isEqualTo(Mode.MIGRATE));
    }

    @Test
    void rejectsUnknownMode() {
        contextRunner
                .withPropertyValues("oks.platform.flyway.mode=repair")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void validateStrategyDoesNotMigrate() {
        Flyway flyway = mock(Flyway.class);

        FlywayModeConfiguration.strategyFor(Mode.VALIDATE).migrate(flyway);

        verify(flyway).validate();
        verify(flyway, never()).migrate();
    }

    @Test
    void migrateStrategyMigrates() {
        Flyway flyway = mock(Flyway.class);

        FlywayModeConfiguration.strategyFor(Mode.MIGRATE).migrate(flyway);

        verify(flyway).migrate();
    }
}
