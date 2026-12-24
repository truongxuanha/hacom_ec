package vn.oks.catalog;

import java.util.List;

/**
 * Takes brands, categories and products from another system. For the worker only: it asks for no permission, because nobody is
 * signed in there.
 */
public interface CatalogImport {

    /**
     * Creates or updates by source id, in one transaction. What is stored becomes what the record says, whoever changed it
     * last; what the batch does not mention stays as it is. A record that cannot be taken is reported, not thrown, and the
     * others are stored all the same.
     * <p>
     * A record may refer to a brand or category of the same batch or to one that is stored already. A parent may come after its
     * children.
     *
     * @throws RuntimeException when the database fails for another reason than the record; nothing of the batch is stored
     *     then. After a {@link org.springframework.dao.PessimisticLockingFailureException} or {@link
     *     org.springframework.dao.QueryTimeoutException} the same batch may succeed
     */
    ImportResult apply(CatalogBatch batch);

    /**
     * How many records were created, updated and found the same already, whatever their kind.
     *
     * @param warnings about records that were taken, but not all of what they say
     */
    record ImportResult(int created, int updated, int unchanged, List<Rejected> rejected, List<Warning> warnings) {

        public ImportResult {
            rejected = List.copyOf(rejected);
            warnings = List.copyOf(warnings);
        }
    }

    /**
     * @param sourceId empty when the record has none
     * @param code of the error, as the API has it
     */
    record Rejected(String sourceId, String code, String detail) {}

    record Warning(String sourceId, String detail) {}
}
