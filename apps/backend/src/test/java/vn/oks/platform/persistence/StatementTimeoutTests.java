package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import vn.oks.TestcontainersConfiguration;

/**
 * Each runtime role sets its own PostgreSQL statement timeout: short for request handling, long for background jobs.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class StatementTimeoutTests {

    @Nested
    @ActiveProfiles("api")
    class ApiProfile {

        @Autowired
        private JdbcTemplate jdbc;

        @Test
        void apiRoleUsesFiveSecondTimeout() {
            assertThat(jdbc.queryForObject("show statement_timeout", String.class))
                    .isEqualTo("5s");
        }
    }

    @Nested
    @ActiveProfiles("worker")
    class WorkerProfile {

        @Autowired
        private JdbcTemplate jdbc;

        @Test
        void workerRoleUsesFiveMinuteTimeout() {
            assertThat(jdbc.queryForObject("show statement_timeout", String.class))
                    .isEqualTo("5min");
        }
    }

    /** Local development runs both roles in one process; the profile listed last wins. */
    @Nested
    @ActiveProfiles({"api", "worker"})
    class BothProfiles {

        @Autowired
        private JdbcTemplate jdbc;

        @Test
        void lastListedProfileWins() {
            assertThat(jdbc.queryForObject("show statement_timeout", String.class))
                    .isEqualTo("5min");
        }
    }
}
