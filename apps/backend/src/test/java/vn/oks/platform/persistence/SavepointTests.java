package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.table;

import java.util.List;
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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.testsupport.FixtureTables;

@SpringBootTest
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class SavepointTests {

    private static final Table<?> PROBE = table(name("platform", "savepoint_probe"));
    private static final Field<Integer> ID = field(name("platform", "savepoint_probe", "id"), SQLDataType.INTEGER);

    @Autowired
    private DSLContext dsl;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private Savepoint savepoint;

    @BeforeEach
    void createFixtureTable() {
        FixtureTables.execAsMigrator("create table if not exists platform.savepoint_probe(id int primary key)");
        dsl.deleteFrom(PROBE).execute();
    }

    @AfterEach
    void cleanUp() {
        dsl.deleteFrom(PROBE).execute();
    }

    /** PostgreSQL refuses every further statement of a transaction after one that failed. */
    @Test
    void aRefusedStatementTakesBackItsOwnWorkOnly() {
        tx.executeWithoutResult(status -> {
            insert(1);
            assertThatThrownBy(() -> savepoint.run(() -> {
                        insert(2);
                        insert(1);
                    }))
                    .isInstanceOf(DuplicateKeyException.class);
            insert(3);
        });

        assertThat(stored()).containsExactly(1, 3);
    }

    /** What a repository does whose method is transactional: it joins, fails, and leaves the transaction doomed. */
    @Test
    void aMarkForRollbackIsTakenAwayAgain() {
        tx.executeWithoutResult(status -> {
            insert(1);
            assertThatThrownBy(() -> savepoint.run(() -> tx.executeWithoutResult(joined -> {
                        insert(2);
                        throw new IllegalStateException("from the repository");
                    })))
                    .hasMessage("from the repository");
        });

        assertThat(stored()).containsExactly(1);
    }

    @Test
    void workThatSucceedsIsStoredWithTheTransactionAndNotBefore() {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                    savepoint.run(() -> insert(1));
                    throw new IllegalStateException("later");
                }))
                .hasMessage("later");
        assertThat(stored()).isEmpty();

        tx.executeWithoutResult(status -> savepoint.run(() -> insert(1)));
        assertThat(stored()).containsExactly(1);
    }

    /** Each part would be stored by itself, and nothing could take the parts before it back. */
    @Test
    void thereIsNoSavepointWithoutATransaction() {
        assertThatThrownBy(() -> savepoint.run(() -> insert(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("transaction");

        assertThat(stored()).isEmpty();
    }

    private void insert(int id) {
        dsl.insertInto(PROBE).set(ID, id).execute();
    }

    private List<Integer> stored() {
        return dsl.select(ID).from(PROBE).orderBy(ID).fetch(ID);
    }
}
