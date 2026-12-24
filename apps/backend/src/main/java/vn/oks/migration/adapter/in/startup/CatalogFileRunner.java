package vn.oks.migration.adapter.in.startup;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Component;
import vn.oks.catalog.CatalogBatch;
import vn.oks.catalog.CatalogBatch.ProductRecord;
import vn.oks.catalog.CatalogImport;
import vn.oks.catalog.CatalogImport.ImportResult;
import vn.oks.migration.MigrationProperties;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Imports the configured catalogue file when the worker starts. Records that are rejected are logged, and the worker goes on.
 * A file that cannot be read, or a batch that fails as a whole, stops the start: a worker that runs would look as if the
 * catalogue was complete. Importing the same file again is safe and picks up what is missing.
 */
@Component
@WorkerRole
class CatalogFileRunner implements ApplicationRunner {

    /** Products in one transaction, or a few more. Others who want to change a brand or category wait for it to end. */
    private static final int BATCH = 50;

    /** Texts of the file end up in the log, where a line break would start a line that looks like one of ours. */
    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}+");

    private static final Logger log = LoggerFactory.getLogger(CatalogFileRunner.class);

    private final MigrationProperties properties;
    private final CatalogImport catalog;

    CatalogFileRunner(MigrationProperties properties, CatalogImport catalog) {
        this.properties = properties;
        this.catalog = catalog;
    }

    @Override
    public void run(ApplicationArguments args) {
        String configured = properties.catalogFile();
        if (configured == null) {
            return;
        }
        Path path = Path.of(configured);
        CatalogFile file = CatalogFile.read(path);
        List<ProductRecord> products = file.products();
        log.info("Importing {}: {} products", path, products.size());

        // On their own: writing brands or categories keeps everyone else from writing products until the end.
        Total groups = new Total();
        importBatch(new CatalogBatch(file.brands(), file.categories(), List.of()), groups, 0, products.size());
        log.info("Imported brands and categories: {}", groups);

        Total total = new Total();
        int done = 0;
        for (List<ProductRecord> next : batches(products)) {
            importBatch(new CatalogBatch(List.of(), List.of(), next), total, done, products.size());
            done += next.size();
        }
        log.info("Imported products: {}", total);
    }

    /**
     * Records with the same source id stay in one batch, however far apart they are in the file: there the later ones are
     * rejected, but in a batch of their own they would replace the first.
     */
    private static List<List<ProductRecord>> batches(List<ProductRecord> products) {
        Map<Object, List<ProductRecord>> bySourceId = new LinkedHashMap<>();
        for (ProductRecord product : products) {
            Object key = product.sourceId() == null ? new Object() : product.sourceId();
            bySourceId.computeIfAbsent(key, none -> new ArrayList<>()).add(product);
        }
        List<List<ProductRecord>> batches = new ArrayList<>();
        List<ProductRecord> open = new ArrayList<>();
        for (List<ProductRecord> same : bySourceId.values()) {
            open.addAll(same);
            if (open.size() >= BATCH) {
                batches.add(open);
                open = new ArrayList<>();
            }
        }
        if (!open.isEmpty()) {
            batches.add(open);
        }
        return batches;
    }

    private void importBatch(CatalogBatch batch, Total total, int done, int all) {
        ImportResult result;
        try {
            result = applyWithOneMoreTry(batch);
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "The catalogue import stopped after " + done + " of " + all
                            + " products; those are stored, and nothing of the batch that failed. Start again to go on",
                    e);
        }
        result.rejected()
                .forEach(rejected -> log.warn(
                        "Rejected {}: {} {}",
                        oneLine(rejected.sourceId()),
                        rejected.code(),
                        oneLine(rejected.detail())));
        result.warnings()
                .forEach(
                        warning -> log.warn("Imported {}: {}", oneLine(warning.sourceId()), oneLine(warning.detail())));
        total.add(result);
    }

    /** Each attempt is a transaction of its own; the first has left nothing behind. */
    private ImportResult applyWithOneMoreTry(CatalogBatch batch) {
        try {
            return catalog.apply(batch);
        } catch (PessimisticLockingFailureException | QueryTimeoutException e) {
            log.warn("A batch got in the way of another transaction and is taken again", e);
            return catalog.apply(batch);
        }
    }

    private static String oneLine(String text) {
        return CONTROL.matcher(text).replaceAll(" ");
    }

    private static final class Total {

        private int created;
        private int updated;
        private int unchanged;
        private int rejected;

        void add(ImportResult result) {
            created += result.created();
            updated += result.updated();
            unchanged += result.unchanged();
            rejected += result.rejected().size();
        }

        @Override
        public String toString() {
            return created + " created, " + updated + " updated, " + unchanged + " unchanged, " + rejected
                    + " rejected";
        }
    }
}
