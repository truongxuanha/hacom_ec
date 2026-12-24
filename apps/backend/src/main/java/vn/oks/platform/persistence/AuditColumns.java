package vn.oks.platform.persistence;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.jooq.Field;
import org.jooq.Table;
import org.jspecify.annotations.Nullable;

/**
 * The columns every table of an aggregate has, {@code version}, {@code created_at}, {@code updated_at}, {@code created_by}
 * and {@code updated_by}, for the {@code set(Map)} of an insert or update. The person is the {@link CurrentActor}.
 */
public final class AuditColumns {

    private AuditColumns() {}

    /** @param version the one the new row starts with */
    public static Map<Field<?>, @Nullable Object> ofInsert(Table<?> table, long version, Clock clock) {
        OffsetDateTime now = Utc.now(clock);
        UUID actor = CurrentActor.id();
        Map<Field<?>, @Nullable Object> columns = new LinkedHashMap<>();
        columns.put(column(table, "version"), version);
        columns.put(column(table, "created_at"), now);
        columns.put(column(table, "updated_at"), now);
        columns.put(column(table, "created_by"), actor);
        columns.put(column(table, "updated_by"), actor);
        return columns;
    }

    /**
     * @param readVersion the version the change was made to, which the condition of the update has to ask for; the row gets
     *     the next one
     */
    public static Map<Field<?>, @Nullable Object> ofUpdate(Table<?> table, long readVersion, Clock clock) {
        Map<Field<?>, @Nullable Object> columns = new LinkedHashMap<>();
        columns.put(column(table, "version"), readVersion + 1);
        columns.put(column(table, "updated_at"), Utc.now(clock));
        columns.put(column(table, "updated_by"), CurrentActor.id());
        return columns;
    }

    private static Field<?> column(Table<?> table, String name) {
        Field<?> column = table.field(name);
        if (column == null) {
            throw new IllegalArgumentException("Table " + table.getName() + " has no column " + name);
        }
        return column;
    }
}
