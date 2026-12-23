package vn.oks.platform.persistence;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jooq.BatchBindStep;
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
 * <b>What gets written.</b> Only the columns that were <em>touched</em> on a desired record, that is set with
 * {@code record.set(...)} (or a mapper that does), are written. An untouched column keeps its stored value on update
 * and takes its database default on insert, so columns the database manages ({@code created_at default now()}, a
 * sequence-fed number…) survive an update. Setting a column to {@code null} is a touch: it writes {@code null}.
 * Records fetched from the database are untouched, so build the desired records by setting values. Every key field
 * must be touched, and no two desired records may share a key.
 * <p>
 * <b>What is not written.</b> A row whose touched non-key columns already hold the desired values is not rewritten
 * ({@code DO UPDATE … WHERE ROW(stored) IS DISTINCT FROM ROW(proposed)}), so a save that changed nothing creates no new
 * row version (no bloat, no index churn) and fires no UPDATE trigger. PostgreSQL still locks the matched row until the
 * transaction ends, and BEFORE INSERT triggers still run.
 * <p>
 * <b>How it is sent.</b> Deletion lists the desired keys in one statement. Upserts are grouped by the set of touched
 * columns (normally one group); each group is one prepared statement run as a JDBC batch with bind variables for every
 * value, so values never appear in SQL text, statements are reused and there is no bind-variable limit per row count.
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
     * @param keyFields columns of the unique constraint that identifies a child; every desired record must have set a
     *     value for each of them
     * @param desired the children that must exist after the call; empty deletes all children in scope
     * @throws IllegalArgumentException when {@code keyFields} or {@code parentScope} is empty, a desired record did not
     *     set (or set to null) a key field, or two desired records have the same key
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

        // Validate everything before the first statement runs.
        Set<List<Object>> seenKeys = new HashSet<>();
        List<RowN> desiredKeys = new ArrayList<>(desired.size());
        Map<List<Field<?>>, List<R>> byTouchedColumns = new LinkedHashMap<>();
        for (R record : desired) {
            desiredKeys.add(keyOf(record, keyFields, seenKeys));
            byTouchedColumns
                    .computeIfAbsent(touchedColumns(table, record), columns -> new ArrayList<>())
                    .add(record);
        }

        dsl.deleteFrom(table)
                .where(parentScope)
                .and(DSL.row(keyFields).notIn(desiredKeys))
                .execute();

        byTouchedColumns.forEach((columns, records) -> upsert(dsl, table, keyFields, columns, records));
    }

    /** One prepared upsert for records that touched the same columns, executed as a batch of bind-value sets. */
    private static <R extends Record> void upsert(
            DSLContext dsl,
            Table<R> table,
            List<? extends Field<?>> keyFields,
            List<Field<?>> columns,
            List<R> records) {
        List<Field<?>> placeholders = new ArrayList<>(columns.size());
        List<Field<?>> updatedColumns = new ArrayList<>(columns.size());
        List<Field<?>> proposedValues = new ArrayList<>(columns.size());
        Map<Field<?>, Field<?>> assignments = new LinkedHashMap<>();
        for (Field<?> column : columns) {
            placeholders.add(placeholder(column));
            if (!keyFields.contains(column)) {
                Field<?> proposed = excluded(column);
                updatedColumns.add(column);
                proposedValues.add(proposed);
                assignments.put(column, proposed);
            }
        }

        var insert = dsl.insertInto(table, columns).values(placeholders).onConflict(keyFields);
        Query upsert = assignments.isEmpty()
                ? insert.doNothing()
                : insert.doUpdate()
                        .set(assignments)
                        .where(DSL.row(updatedColumns).isDistinctFrom(DSL.row(proposedValues)));

        BatchBindStep batch = dsl.batch(upsert);
        for (R record : records) {
            Object[] values = new Object[columns.size()];
            for (int i = 0; i < values.length; i++) {
                values[i] = record.get(columns.get(i));
            }
            batch = batch.bind(values);
        }
        batch.execute();
    }

    /** The columns the record touched, in table order, so records with the same shape share one statement. */
    private static List<Field<?>> touchedColumns(Table<?> table, Record record) {
        List<Field<?>> touched = new ArrayList<>();
        for (Field<?> field : table.fields()) {
            if (record.touched(field)) {
                touched.add(field);
            }
        }
        return touched;
    }

    /**
     * The key of a record as a row of typed values. A key field that was not touched would be missing from the INSERT,
     * and a null key would make {@code NOT IN} match nothing, so both are refused.
     */
    private static RowN keyOf(Record record, List<? extends Field<?>> keyFields, Set<List<Object>> seenKeys) {
        List<Field<?>> values = new ArrayList<>(keyFields.size());
        List<Object> key = new ArrayList<>(keyFields.size());
        for (Field<?> keyField : keyFields) {
            if (!record.touched(keyField)) {
                throw new IllegalArgumentException("Desired record did not set key field " + keyField.getName()
                        + "; only fields set on a record are written, so the key would be missing from the insert");
            }
            values.add(valueOf(record, keyField, key));
        }
        if (!seenKeys.add(key)) {
            throw new IllegalArgumentException("Two desired records have the same key (" + keyFields + ")");
        }
        return DSL.row(values);
    }

    private static <T> Field<T> valueOf(Record record, Field<T> keyField, List<Object> key) {
        T value = record.get(keyField);
        if (value == null) {
            throw new IllegalArgumentException("Desired record has no value for key field " + keyField.getName());
        }
        key.add(value);
        return DSL.val(value, keyField);
    }

    private static <T> Field<T> placeholder(Field<T> field) {
        return DSL.val(null, field);
    }

    private static <T> Field<T> excluded(Field<T> field) {
        return DSL.excluded(field);
    }
}
