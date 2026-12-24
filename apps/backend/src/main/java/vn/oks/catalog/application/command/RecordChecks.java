package vn.oks.catalog.application.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import vn.oks.catalog.domain.CatalogErrorCode;
import vn.oks.catalog.domain.Texts;
import vn.oks.shared.error.DomainException;

/** What every kind of imported record has to have. */
final class RecordChecks {

    /** Far more than an id needs, and far less than an index of PostgreSQL can take. */
    private static final int MAX_ID_LENGTH = 200;

    private RecordChecks() {}

    static String required(@Nullable String value, String field, CatalogErrorCode code) {
        if (value == null || value.isBlank()) {
            throw new DomainException(code, field + " must not be empty.");
        }
        return value;
    }

    /** Whether a record can have this id. A reference to any other leads nowhere, and must not get into a query. */
    static boolean isId(@Nullable String sourceId) {
        return sourceId != null
                && !sourceId.isBlank()
                && sourceId.length() <= MAX_ID_LENGTH
                && Texts.isStorable(sourceId);
    }

    static DomainException notAnId(CatalogErrorCode code) {
        return new DomainException(
                code,
                "A source id has at most " + MAX_ID_LENGTH
                        + " characters, without a NUL character or half of a surrogate pair.");
    }

    /** In the order of the file. A record without a usable id is rejected, and so is a second one with the same. */
    static <T> Map<String, T> bySourceId(
            List<T> records, Function<T, @Nullable String> idOf, CatalogErrorCode code, ImportReport report) {
        Map<String, T> found = new LinkedHashMap<>();
        int number = 0;
        for (T record : records) {
            number++;
            String sourceId = idOf.apply(record);
            if (sourceId == null || sourceId.isBlank()) {
                report.reject(
                        sourceId,
                        new DomainException(code, "Record " + number + " of its kind in the batch has no source id."));
            } else if (!isId(sourceId)) {
                report.reject(sourceId, notAnId(code));
            } else if (found.putIfAbsent(sourceId, record) != null) {
                report.reject(sourceId, new DomainException(code, "Another record before it has the same source id."));
            }
        }
        return found;
    }
}
