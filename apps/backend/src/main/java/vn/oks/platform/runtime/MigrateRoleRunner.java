package vn.oks.platform.runtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import vn.oks.shared.runtime.Roles;

/**
 * Ends the {@code migrate} role with exit code 0. Flyway has run while the context was starting; a failed migration stops
 * the start, so this is never reached and the process exits with an error.
 */
@Component
@Profile(Roles.MIGRATE)
class MigrateRoleRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MigrateRoleRunner.class);

    private final ApplicationContext context;
    private final Exiter exiter;

    MigrateRoleRunner(ApplicationContext context, ObjectProvider<Exiter> exiter) {
        this.context = context;
        this.exiter = exiter.getIfAvailable(() -> System::exit);
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("Migrations applied");
        exiter.exit(SpringApplication.exit(context, () -> 0));
    }
}
