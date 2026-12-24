package vn.oks.catalog.application.command;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import vn.oks.catalog.CatalogImport.ImportResult;
import vn.oks.catalog.CatalogImport.Rejected;
import vn.oks.catalog.CatalogImport.Warning;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** What became of each record of a batch. */
final class ImportReport {

    /** Texts of the file end up here and in the log, however long they are. */
    private static final int MAX_LENGTH = 500;

    private int created;
    private int updated;
    private int unchanged;
    private final List<Rejected> rejected = new ArrayList<>();
    private final List<Warning> warnings = new ArrayList<>();

    void created() {
        created++;
    }

    void updated() {
        updated++;
    }

    void unchanged() {
        unchanged++;
    }

    void warn(String sourceId, String detail) {
        warnings.add(new Warning(sourceId, detail));
    }

    void reject(@Nullable String sourceId, DomainException reason) {
        rejected.add(new Rejected(
                sourceId == null || sourceId.isBlank() ? "" : shortened(sourceId),
                reason.errorCode().code(),
                shortened(String.valueOf(reason.getMessage()))));
    }

    private static String shortened(String text) {
        return text.length() <= MAX_LENGTH ? text : text.substring(0, MAX_LENGTH) + "…";
    }

    /** Any other error of the database is not the fault of the record, and is not caught. */
    void reject(@Nullable String sourceId, DataIntegrityViolationException reason) {
        String cause = String.valueOf(reason.getMostSpecificCause().getMessage());
        reject(
                sourceId,
                new DomainException(
                        PlatformErrorCode.CONFLICT,
                        "The database refuses the record: "
                                + cause.lines().findFirst().orElse("")));
    }

    ImportResult result() {
        return new ImportResult(created, updated, unchanged, rejected, warnings);
    }
}
