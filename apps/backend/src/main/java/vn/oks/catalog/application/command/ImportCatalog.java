package vn.oks.catalog.application.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.CatalogBatch;
import vn.oks.catalog.CatalogImport;
import vn.oks.catalog.application.command.ImportTaxonomy.Changed;
import vn.oks.catalog.application.port.out.ProductPageProjector;
import vn.oks.catalog.application.port.out.TaxonomyRepository;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.events.CategoriesChanged;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.routing.SlugRegistry.SlugChange;

/**
 * Takes the locks in the order of every write to the catalogue (see {@link TaxonomyRepository}). A batch without brands and
 * categories lets others store products at the same time.
 */
@Service
class ImportCatalog implements CatalogImport {

    private final TaxonomyRepository taxonomy;
    private final ImportTaxonomy brandsAndCategories;
    private final ImportProducts products;
    private final ProductStorage storage;
    private final ProductPageProjector pages;
    private final ApplicationEventPublisher events;

    ImportCatalog(
            TaxonomyRepository taxonomy,
            ImportTaxonomy brandsAndCategories,
            ImportProducts products,
            ProductStorage storage,
            ProductPageProjector pages,
            ApplicationEventPublisher events) {
        this.taxonomy = taxonomy;
        this.brandsAndCategories = brandsAndCategories;
        this.products = products;
        this.storage = storage;
        this.pages = pages;
        this.events = events;
    }

    @Override
    @Transactional
    public ImportResult apply(CatalogBatch batch) {
        if (batch.brands().isEmpty() && batch.categories().isEmpty()) {
            taxonomy.lockAgainstChanges();
        } else {
            taxonomy.lockForChanges();
        }
        ImportReport report = new ImportReport();
        Changed changed = brandsAndCategories.apply(batch.brands(), batch.categories(), report);
        Map<ProductId, SlugChange> stored = products.apply(batch.products(), report);

        // The products of the batch first: their pages have the new names then, and are not reported twice.
        List<Change> changes = new ArrayList<>(storage.rebuildPages(stored));
        changes.addAll(pages.rebuildOfBrands(changed.brands()));
        changes.addAll(pages.rebuildOfCategories(changed.categories().ofProducts()));
        if (changed.categories().any()) {
            events.publishEvent(new CategoriesChanged(changed.categories().slugs(), taxonomy.findCategorySlugs()));
        }
        if (!changes.isEmpty()) {
            events.publishEvent(new ProductsChanged(changes));
        }
        return report.result();
    }
}
