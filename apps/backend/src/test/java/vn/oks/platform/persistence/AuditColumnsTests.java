package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.jooq.Record;
import org.jooq.TableField;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.jooq.impl.TableImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class AuditColumnsTests {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-24T03:04:05Z");
    private static final Clock CLOCK = Clock.fixed(Instant.from(NOW), ZoneOffset.UTC);
    private static final UUID EDITOR = UUID.fromString("019b4d5e-0000-7000-8000-000000000001");

    /** Shaped like generated jOOQ code. */
    private static final class Aggregates extends TableImpl<Record> {

        final TableField<Record, Long> version = createField(DSL.name("version"), SQLDataType.BIGINT, this);
        final TableField<Record, OffsetDateTime> createdAt =
                createField(DSL.name("created_at"), SQLDataType.TIMESTAMPWITHTIMEZONE, this);
        final TableField<Record, OffsetDateTime> updatedAt =
                createField(DSL.name("updated_at"), SQLDataType.TIMESTAMPWITHTIMEZONE, this);
        final TableField<Record, UUID> createdBy = createField(DSL.name("created_by"), SQLDataType.UUID, this);
        final TableField<Record, UUID> updatedBy = createField(DSL.name("updated_by"), SQLDataType.UUID, this);

        private Aggregates() {
            super(DSL.name("aggregates"));
        }
    }

    private static final class WithoutThem extends TableImpl<Record> {

        private WithoutThem() {
            super(DSL.name("without_them"));
        }
    }

    private static final Aggregates TABLE = new Aggregates();

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void aNewRowIsCreatedAndUpdatedByTheSamePersonAtTheSameTime() {
        signIn();

        assertThat(AuditColumns.ofInsert(TABLE, 0, CLOCK))
                .hasSize(5)
                .containsEntry(TABLE.version, 0L)
                .containsEntry(TABLE.createdAt, NOW)
                .containsEntry(TABLE.updatedAt, NOW)
                .containsEntry(TABLE.createdBy, EDITOR)
                .containsEntry(TABLE.updatedBy, EDITOR);
    }

    @Test
    void aChangedRowGetsTheNextVersionAndKeepsWhoCreatedIt() {
        signIn();

        assertThat(AuditColumns.ofUpdate(TABLE, 7, CLOCK))
                .hasSize(3)
                .containsEntry(TABLE.version, 8L)
                .containsEntry(TABLE.updatedAt, NOW)
                .containsEntry(TABLE.updatedBy, EDITOR);
    }

    /** Written as null and not left out: an update by the system must not keep the name of the last editor. */
    @Test
    void theSystemIsNobody() {
        assertThat(AuditColumns.ofInsert(TABLE, 0, CLOCK))
                .containsEntry(TABLE.createdBy, null)
                .containsEntry(TABLE.updatedBy, null);
        assertThat(AuditColumns.ofUpdate(TABLE, 0, CLOCK)).containsEntry(TABLE.updatedBy, null);
    }

    @Test
    void aTableWithoutTheColumnsIsAMistakeOfTheCaller() {
        assertThatThrownBy(() -> AuditColumns.ofUpdate(new WithoutThem(), 0, CLOCK))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("without_them")
                .hasMessageContaining("version");
    }

    private static void signIn() {
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken(EDITOR.toString(), "n/a", "ROLE_ADMINISTRATOR"));
    }
}
