package vn.oks.catalog.adapter.out.persistence;

import static vn.oks.jooq.catalog.Tables.BRANDS;
import static vn.oks.jooq.catalog.Tables.CATEGORIES;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.application.port.out.TaxonomyRepository;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CatalogErrorCode;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.jooq.catalog.tables.records.BrandsRecord;
import vn.oks.jooq.catalog.tables.records.CategoriesRecord;
import vn.oks.platform.persistence.CurrentActor;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

@Repository
class JooqTaxonomyRepository implements TaxonomyRepository {

    private final DSLContext dsl;
    private final Clock clock;

    JooqTaxonomyRepository(DSLContext dsl, Clock clock) {
        this.dsl = dsl;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockAgainstChanges() {
        TaxonomyLock.forProductChange(dsl);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForChanges() {
        TaxonomyLock.forTaxonomyChange(dsl);
    }

    @Override
    public Optional<Brand> findBrand(BrandId id) {
        return dsl.selectFrom(BRANDS).where(BRANDS.ID.eq(id.value())).fetchOptional(JooqTaxonomyRepository::toDomain);
    }

    @Override
    public List<Brand> findBrandsBySourceIds(Collection<String> sourceIds) {
        return dsl.selectFrom(BRANDS).where(BRANDS.SOURCE_ID.in(sourceIds)).fetch(JooqTaxonomyRepository::toDomain);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(Brand brand) {
        TaxonomyLock.forTaxonomyChange(dsl);
        OffsetDateTime now = now();
        UUID actor = CurrentActor.id();
        dsl.insertInto(BRANDS)
                .set(BRANDS.ID, brand.id().value())
                .set(BRANDS.NAME, brand.name())
                .set(BRANDS.SOURCE_ID, brand.sourceId())
                .set(BRANDS.VERSION, brand.version())
                .set(BRANDS.CREATED_AT, now)
                .set(BRANDS.UPDATED_AT, now)
                .set(BRANDS.CREATED_BY, actor)
                .set(BRANDS.UPDATED_BY, actor)
                .execute();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void update(Brand brand) {
        TaxonomyLock.forTaxonomyChange(dsl);
        int updated = dsl.update(BRANDS)
                .set(BRANDS.NAME, brand.name())
                .set(BRANDS.VERSION, brand.version() + 1)
                .set(BRANDS.UPDATED_AT, now())
                .set(BRANDS.UPDATED_BY, CurrentActor.id())
                .where(BRANDS.ID.eq(brand.id().value()))
                .and(BRANDS.VERSION.eq(brand.version()))
                .execute();
        requireUpdated(updated, "brand");
    }

    @Override
    public List<Category> findCategories(Collection<CategoryId> ids) {
        return dsl.selectFrom(CATEGORIES)
                .where(CATEGORIES.ID.in(ids.stream().map(CategoryId::value).toList()))
                .fetch(JooqTaxonomyRepository::toDomain);
    }

    @Override
    public List<Category> findCategoriesBySourceIds(Collection<String> sourceIds) {
        return dsl.selectFrom(CATEGORIES)
                .where(CATEGORIES.SOURCE_ID.in(sourceIds))
                .fetch(JooqTaxonomyRepository::toDomain);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(Category category) {
        TaxonomyLock.forTaxonomyChange(dsl);
        OffsetDateTime now = now();
        UUID actor = CurrentActor.id();
        dsl.insertInto(CATEGORIES)
                .set(CATEGORIES.ID, category.id().value())
                .set(CATEGORIES.SOURCE_ID, category.sourceId())
                .set(columns(category.content()))
                .set(CATEGORIES.VERSION, category.version())
                .set(CATEGORIES.CREATED_AT, now)
                .set(CATEGORIES.UPDATED_AT, now)
                .set(CATEGORIES.CREATED_BY, actor)
                .set(CATEGORIES.UPDATED_BY, actor)
                .execute();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void update(Category category) {
        // Also keeps two moves apart that are fine on their own and a loop together.
        TaxonomyLock.forTaxonomyChange(dsl);
        CategoryId parent = category.content().parentId();
        if (parent != null && CategoryTree.above(dsl, List.of(parent.value())).contains(category.id())) {
            throw new DomainException(
                    CatalogErrorCode.INVALID_CATEGORY, "A category cannot be inside one of its own subcategories.");
        }
        int updated = dsl.update(CATEGORIES)
                .set(columns(category.content()))
                .set(CATEGORIES.VERSION, category.version() + 1)
                .set(CATEGORIES.UPDATED_AT, now())
                .set(CATEGORIES.UPDATED_BY, CurrentActor.id())
                .where(CATEGORIES.ID.eq(category.id().value()))
                .and(CATEGORIES.VERSION.eq(category.version()))
                .execute();
        requireUpdated(updated, "category");
    }

    static Brand toDomain(BrandsRecord row) {
        return Brand.restore(new BrandId(row.getId()), row.getSourceId(), row.getName(), row.getVersion());
    }

    static Category toDomain(CategoriesRecord row) {
        UUID parent = row.getParentId();
        return Category.restore(
                new CategoryId(row.getId()),
                row.getSourceId(),
                new Category.Content(
                        row.getName(),
                        row.getSlug(),
                        parent == null ? null : new CategoryId(parent),
                        row.getPosition()),
                row.getVersion());
    }

    private static CategoriesRecord columns(Category.Content content) {
        CategoryId parent = content.parentId();
        CategoriesRecord row = new CategoriesRecord();
        row.set(CATEGORIES.NAME, content.name());
        row.set(CATEGORIES.SLUG, content.slug());
        row.set(CATEGORIES.PARENT_ID, parent == null ? null : parent.value());
        row.set(CATEGORIES.POSITION, content.position());
        return row;
    }

    private static void requireUpdated(int rows, String what) {
        if (rows == 0) {
            throw new DomainException(
                    PlatformErrorCode.PRECONDITION_FAILED,
                    "The " + what + " was changed in the meantime; read it again");
        }
    }

    private OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }
}
