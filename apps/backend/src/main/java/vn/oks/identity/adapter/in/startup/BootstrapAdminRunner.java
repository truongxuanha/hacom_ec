package vn.oks.identity.adapter.in.startup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import vn.oks.identity.IdentityProperties;
import vn.oks.identity.application.command.BootstrapAdmin;
import vn.oks.shared.runtime.ApiRole;

/**
 * Makes the first administrator when the api starts with an address and a password for it and there is no user yet. Only
 * the api does: the {@code migrate} role ends right after the schema is applied, and a worker has no one to sign in.
 * <p>
 * A value that cannot be an account (an address that is none, a password that is too weak) stops the start. Starting
 * without any administrator would leave an application nobody can sign in to, and no one looking at it would know why.
 */
@Component
@ApiRole
class BootstrapAdminRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminRunner.class);

    private final IdentityProperties properties;
    private final BootstrapAdmin bootstrap;

    BootstrapAdminRunner(IdentityProperties properties, BootstrapAdmin bootstrap) {
        this.properties = properties;
        this.bootstrap = bootstrap;
    }

    @Override
    public void run(ApplicationArguments args) {
        IdentityProperties.Bootstrap settings = properties.bootstrap();
        String email = settings.email();
        String password = settings.password();
        if (email == null || password == null) {
            log.debug("No first administrator is configured");
            return;
        }
        // The logs go to a log store: they name the account by its id, never by its address.
        bootstrap
                .execute(email, settings.name(), password)
                .ifPresentOrElse(
                        id -> log.info(
                                "The first administrator {} was created; the password has to be changed at the first sign-in",
                                id.value()),
                        () -> log.info("There are users already: the settings of the first administrator are ignored"));
    }
}
