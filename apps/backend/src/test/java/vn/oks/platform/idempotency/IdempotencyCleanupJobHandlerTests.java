package vn.oks.platform.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import vn.oks.TestcontainersConfiguration;
import vn.oks.testsupport.FixtureTables;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("api")
class IdempotencyCleanupJobHandlerTests {

    @Autowired
    private IdempotencyCleanupJobHandler handler;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void removesOnlyExpiredKeys() {
        FixtureTables.execAsMigrator("truncate platform.idempotency_keys");
        insertKey("expired-yesterday", "now() - interval '1 day'");
        insertKey("expires-tomorrow", "now() + interval '1 day'");

        handler.handle(new IdempotencyCleanupJob());

        assertThat(jdbc.queryForList("select scope from platform.idempotency_keys", String.class))
                .containsExactly("expires-tomorrow");
    }

    private void insertKey(String scope, String expiresAt) {
        jdbc.update("insert into platform.idempotency_keys(key, scope, request_hash, created_at, expires_at) "
                + "values (gen_random_uuid(), '" + scope + "', 'hash', now(), " + expiresAt + ")");
    }
}
