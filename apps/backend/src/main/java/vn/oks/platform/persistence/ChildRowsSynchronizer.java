package vn.oks.platform.persistence;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Query;
import org.jooq.Record;
import org.jooq.RowN;
import org.jooq.Table;
import org.jooq.impl.DSL;

/**
 * Makes the stored children of one parent equal to a desired list: inserts the missing ones, updates the ones that
 * changed and deletes the ones that are gone.
 * <p>
 * Use it from a write adapter when an aggregate owns a child collection (variants of a product, images of a post…)
 * and the domain hands over the whole desired state. It runs on the caller's transaction, so call it inside one.
 * <p>
 * Requirements on the child table:
 * <ul>
 *   <li>it has a unique constraint (a primary key is fine) on exactly {@code keyFields}, because the upsert is
 *       {@code INSERT … ON CONFLICT (keyFields) DO UPDATE};</li>
 *   <li>{@code keyFields} identify one child among all rows of the table, so they usually include the parent column
 *       (for a child row with its own id, that id alone is enough);</li>
 *   <li>{@code parentScope} selects every row of the parent being synchronised and nothing else. Rows outside the
 *       scope are never deleted.</li>
 * </ul>
 * <p>
 * The upsert matches on {@code keyFields} only, not on the scope: when the key leaves out the parent column and a
 * desired record carries the key of a row that belongs to another parent, that row is overwritten. Keep the parent
 * column in {@code keyFields}, or use child ids that are unique across parents, so this cannot happen.
 * <p>
 * A desired record replaces the stored row: every non-key column takes the value of the desired record, and a column
 * that is not set on it falls back to its default (or null). Pass complete rows.
 * <p>
 * The deletion lists every desired key in one statement and the upserts go out as one JDBC batch, which suits
 * collections of up to a few hundred children.
 */
public final class ChildRowsSynchronizer {

    private ChildRowsSynchronizer() {}

    /**
     * Makes the rows of {@code table} that match {@code parentScope} equal to {@code desired}.
     *
     * @param dsl jOOQ context bound to the current transaction
     * @param table the child table
     * @param parentScope condition that selects all children of the parent (for example {@code CHILD.PARENT_ID.eq(id)});
     *     must not be empty
     * @param keyFields columns of the unique constraint that identifies a child; every desired record must have a value
     *     for each of them
     * @param desired the children that must exist after the call; empty deletes all children in scope
     * @throws IllegalArgumentException when {@code keyFields} or {@code parentScope} is empty, or a desired record lacks
     *     a key value
     */
    public static <R extends Record> void sync(
            DSLContext dsl,
            Table<R> table,
            Condition parentScope,
            List<? extends Field<?>> keyFields,
            Collection<? extends R> desired) {
        if (keyFields.isEmpty()) {
            throw new IllegalArgumentException("keyFields must not be empty");
        }
        if (parentScope.equals(DSL.noCondition())) {
            // An empty scope would turn "delete the children of one parent" into "delete the whole table".
            throw new IllegalArgumentException("parentScope must select the children of one parent");
        }

        if (desired.isEmpty()) {
            dsl.deleteFrom(table).where(parentScope).execute();
            return;
        }

        List<RowN> desiredKeys = new ArrayList<>(desired.size());
        for (R record : desired) {
            desiredKeys.add(keyOf(record, keyFields));
        }
        dsl.deleteFrom(table)
                .where(parentScope)
                .and(DSL.row(keyFields).notIn(desiredKeys))
                .execute();

        Map<Field<?>, Field<?>> takeProposedValue = new LinkedHashMap<>();
        for (Field<?> field : table.fields()) {
            if (!keyFields.contains(field)) {
                takeProposedValue.put(field, excluded(field));
            }
        }
        List<Query> upserts = new ArrayList<>(desired.size());
        for (R record : desired) {
            var insert = dsl.insertInto(table).set(record).onConflict(keyFields);
            upserts.add(
                    takeProposedValue.isEmpty()
                            ? insert.doNothing()
                            : insert.doUpdate().set(takeProposedValue));
        }
        dsl.batch(upserts).execute();
    }

    /** The key of a record as a row of typed values; a missing value would make {@code NOT IN} match nothing. */
    private static RowN keyOf(Record record, List<? extends Field<?>> keyFields) {
        List<Field<?>> values = new ArrayList<>(keyFields.size());
        for (Field<?> keyField : keyFields) {
            values.add(valueOf(record, keyField));
        }
        return DSL.row(values);
    }

    private static <T> Field<T> valueOf(Record record, Field<T> keyField) {
        T value = record.get(keyField);
        if (value == null) {
            throw new IllegalArgumentException("Desired record has no value for key field " + keyField.getName());
        }
        return DSL.val(value, keyField);
    }

    private static <T> Field<T> excluded(Field<T> field) {
        return DSL.excluded(field);
    }
}
