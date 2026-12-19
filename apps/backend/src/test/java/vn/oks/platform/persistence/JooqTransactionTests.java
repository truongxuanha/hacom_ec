package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.table;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Table;
import org.jooq.impl.SQLDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.testsupport.FixtureTables;

/**
 * jOOQ statements must join the transaction Spring manages: a rollback undoes them, a commit keeps them.
 */
@SpringBootTest
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class JooqTransactionTests {

    private static final Table<?> TX_PROBE = table(name("platform", "tx_probe"));
    private static final Field<Integer> ID = field(name("platform", "tx_probe", "id"), SQLDataType.INTEGER);

    @Autowired
    private DSLContext dsl;

    @Autowired
    private TransactionTemplate tx;

    @BeforeEach
    void createFixtureTable() {
        // Not @BeforeAll: the platform schema only exists once the Spring context has run Flyway.
        FixtureTables.execAsMigrator("create table if not exists platform.tx_probe(id int primary key)");
        dsl.deleteFrom(TX_PROBE).execute();
    }

    @AfterEach
    void cleanUp() {
        dsl.deleteFrom(TX_PROBE).execute();
    }

    @Test
    void jooqWritesRollBackWithSpringTransaction() {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                    dsl.insertInto(TX_PROBE).set(ID, 1).execute();
                    throw new IllegalStateException("rollback");
                }))
                .isInstanceOf(IllegalStateException.class);

        assertThat(dsl.fetchCount(TX_PROBE)).isZero();
    }

    @Test
    void jooqWritesCommitWithSpringTransaction() {
        tx.executeWithoutResult(status -> dsl.insertInto(TX_PROBE).set(ID, 1).execute());

        assertThat(dsl.fetchCount(TX_PROBE)).isOne();
    }
}
