package vn.oks.platform.persistence;

import org.jooq.SQLDialect;
import org.springframework.boot.jooq.autoconfigure.DefaultConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * jOOQ settings shared by every role.
 * <p>
 * Spring Boot builds the {@code DSLContext} and wires jOOQ to Spring's transaction manager
 * ({@code SpringTransactionProvider}), so a {@code @Transactional} method or a {@code TransactionTemplate} covers
 * jOOQ statements too. This class only pins what must not depend on auto-detection.
 */
// Named explicitly: the default bean name "jooqConfiguration" is taken by Boot's own org.jooq.Configuration bean.
@Configuration(value = "oksJooqConfiguration", proxyBeanMethods = false)
class JooqConfiguration {

    @Bean
    DefaultConfigurationCustomizer oksJooqConfigurationCustomizer() {
        return configuration -> {
            // Fixed instead of detected from the JDBC URL: the SQL we write (ON CONFLICT, multiset) is PostgreSQL.
            configuration.set(SQLDialect.POSTGRES);
            // Tables live in per-module schemas and the app role's search_path does not include them: always qualify.
            configuration.settings().withRenderSchema(true);
        };
    }
}
