package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.f4b6a3.uuid.UuidCreator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.TableField;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.jooq.impl.TableImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.testsupport.FixtureTables;

@SpringBootTest
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class ChildRowsSynchronizerTests {

    private static final UUID P1 = UuidCreator.getTimeOrderedEpoch();
    private static final UUID P2 = UuidCreator.getTimeOrderedEpoch();

    /** Child table with a composite key, shaped like generated jOOQ code. */
    private static final class SyncProbe extends TableImpl<Record> {
        static final SyncProbe SYNC_PROBE = new SyncProbe();

        final TableField<Record, UUID> PARENT_ID =
                createField(DSL.name("parent_id"), SQLDataType.UUID.nullable(false), this);
        final TableField<Record, String> CHILD_KEY =
                createField(DSL.name("child_key"), SQLDataType.CLOB.nullable(false), this);
        final TableField<Record, String> LABEL = createField(DSL.name("label"), SQLDataType.CLOB, this);

        private SyncProbe() {
            super(DSL.name("sync_probe"), DSL.schema(DSL.name("platform")));
        }
    }

    /** Child table whose row is identified by a single column. */
    private static final class SyncProbeSingle extends TableImpl<Record> {
        static final SyncProbeSingle SYNC_PROBE_SINGLE = new SyncProbeSingle();

        final TableField<Record, UUID> ID = createField(DSL.name("id"), SQLDataType.UUID.nullable(false), this);
        final TableField<Record, UUID> PARENT_ID =
                createField(DSL.name("parent_id"), SQLDataType.UUID.nullable(false), this);
        final TableField<Record, String> LABEL = createField(DSL.name("label"), SQLDataType.CLOB, this);

        private SyncProbeSingle() {
            super(DSL.name("sync_probe_single"), DSL.schema(DSL.name("platform")));
        }
    }

    private static final SyncProbe PROBE = SyncProbe.SYNC_PROBE;
    private static final SyncProbeSingle SINGLE = SyncProbeSingle.SYNC_PROBE_SINGLE;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private TransactionTemplate tx;

    @BeforeEach
    void createFixtureTables() {
        // Not @BeforeAll: the platform schema only exists once the Spring context has run Flyway.
        FixtureTables.execAsMigrator("create table if not exists platform.sync_probe("
                + "parent_id uuid not null, child_key text not null, label text, primary key (parent_id, child_key))");
        FixtureTables.execAsMigrator("create table if not exists platform.sync_probe_single("
                + "id uuid primary key, parent_id uuid not null, label text)");
        dsl.deleteFrom(PROBE).execute();
        dsl.deleteFrom(SINGLE).execute();
    }

    @Test
    void insertsNewChildren() {
        sync(P1, child(P1, "a", "first"), child(P1, "b", "second"));

        assertThat(labelsOf(P1)).containsExactlyInAnyOrderEntriesOf(Map.of("a", "first", "b", "second"));
    }

    @Test
    void updatesChangedChildren() {
        sync(P1, child(P1, "a", "first"), child(P1, "b", "second"));

        sync(P1, child(P1, "a", "renamed"), child(P1, "b", "second"));

        assertThat(labelsOf(P1)).containsExactlyInAnyOrderEntriesOf(Map.of("a", "renamed", "b", "second"));
    }

    @Test
    void deletesChildrenMissingFromDesiredSet() {
        sync(P1, child(P1, "a", "first"), child(P1, "b", "second"));

        sync(P1, child(P1, "a", "first"));

        assertThat(labelsOf(P1)).containsExactlyEntriesOf(Map.of("a", "first"));
    }

    @Test
    void emptyDesiredSetDeletesAllChildrenOfParent() {
        sync(P1, child(P1, "a", "first"), child(P1, "b", "second"));

        sync(P1);

        assertThat(labelsOf(P1)).isEmpty();
    }

    @Test
    void leavesOtherParentsUntouched() {
        sync(P2, child(P2, "x", "other"), child(P2, "y", "other"));
        sync(P1, child(P1, "a", "first"));

        sync(P1, child(P1, "b", "second"));
        assertThat(labelsOf(P2)).hasSize(2);

        sync(P1);
        assertThat(labelsOf(P2)).containsExactlyInAnyOrderEntriesOf(Map.of("x", "other", "y", "other"));
    }

    @Test
    void appliesInsertUpdateAndDeleteInOneCall() {
        sync(P1, child(P1, "keep", "old"), child(P1, "drop", "gone"));

        sync(P1, child(P1, "keep", "new"), child(P1, "add", "fresh"));

        assertThat(labelsOf(P1)).containsExactlyInAnyOrderEntriesOf(Map.of("keep", "new", "add", "fresh"));
    }

    @Test
    void worksWithSingleColumnKey() {
        UUID keep = UuidCreator.getTimeOrderedEpoch();
        UUID drop = UuidCreator.getTimeOrderedEpoch();
        UUID other = UuidCreator.getTimeOrderedEpoch();
        syncSingle(P1, single(keep, P1, "keep"), single(drop, P1, "drop"));
        syncSingle(P2, single(other, P2, "other"));

        syncSingle(P1, single(keep, P1, "renamed"));

        assertThat(dsl.select(SINGLE.ID, SINGLE.LABEL).from(SINGLE).fetchMap(SINGLE.ID, SINGLE.LABEL))
                .containsExactlyInAnyOrderEntriesOf(Map.of(keep, "renamed", other, "other"));
    }

    @Test
    void runsInsideTheCallersTransaction() {
        sync(P1, child(P1, "a", "first"));

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                    ChildRowsSynchronizer.sync(
                            dsl, PROBE, PROBE.PARENT_ID.eq(P1), List.of(PROBE.PARENT_ID, PROBE.CHILD_KEY), List.of());
                    throw new IllegalStateException("rollback");
                }))
                .isInstanceOf(IllegalStateException.class);

        assertThat(labelsOf(P1)).containsExactlyEntriesOf(Map.of("a", "first"));
    }

    @Test
    void refusesToSyncWithoutParentScope() {
        sync(P1, child(P1, "a", "first"));

        assertThatThrownBy(() -> ChildRowsSynchronizer.sync(
                        dsl, PROBE, DSL.noCondition(), List.of(PROBE.PARENT_ID, PROBE.CHILD_KEY), List.of()))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(labelsOf(P1)).hasSize(1);
    }

    @Test
    void refusesToSyncWithoutKeyFields() {
        assertThatThrownBy(() -> ChildRowsSynchronizer.sync(dsl, PROBE, PROBE.PARENT_ID.eq(P1), List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesDesiredRecordWithoutKeyValue() {
        sync(P1, child(P1, "a", "first"));
        Record withoutKey = dsl.newRecord(PROBE);
        withoutKey.set(PROBE.PARENT_ID, P1);

        // A null key would make NOT IN match nothing, so nothing would be deleted: fail instead of syncing wrongly.
        assertThatThrownBy(() -> sync(P1, withoutKey)).isInstanceOf(IllegalArgumentException.class);

        assertThat(labelsOf(P1)).containsExactlyEntriesOf(Map.of("a", "first"));
    }

    private void sync(UUID parent, Record... desired) {
        tx.executeWithoutResult(status -> ChildRowsSynchronizer.sync(
                dsl, PROBE, PROBE.PARENT_ID.eq(parent), List.of(PROBE.PARENT_ID, PROBE.CHILD_KEY), List.of(desired)));
    }

    private void syncSingle(UUID parent, Record... desired) {
        tx.executeWithoutResult(status -> ChildRowsSynchronizer.sync(
                dsl, SINGLE, SINGLE.PARENT_ID.eq(parent), List.of(SINGLE.ID), List.of(desired)));
    }

    private Record child(UUID parent, String key, String label) {
        Record record = dsl.newRecord(PROBE);
        record.set(PROBE.PARENT_ID, parent);
        record.set(PROBE.CHILD_KEY, key);
        record.set(PROBE.LABEL, label);
        return record;
    }

    private Record single(UUID id, UUID parent, String label) {
        Record record = dsl.newRecord(SINGLE);
        record.set(SINGLE.ID, id);
        record.set(SINGLE.PARENT_ID, parent);
        record.set(SINGLE.LABEL, label);
        return record;
    }

    private Map<String, String> labelsOf(UUID parent) {
        return dsl.select(PROBE.CHILD_KEY, PROBE.LABEL)
                .from(PROBE)
                .where(PROBE.PARENT_ID.eq(parent))
                .fetchMap(PROBE.CHILD_KEY, PROBE.LABEL);
    }
}
