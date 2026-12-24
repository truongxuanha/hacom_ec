package vn.oks.catalog.domain;

import org.jmolecules.ddd.annotation.AggregateRoot;
import org.jmolecules.ddd.annotation.Identity;
import org.jspecify.annotations.Nullable;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.text.Texts;

/** A group of products, with a page of its own; groups can be inside another. */
@AggregateRoot
public final class Category {

    @Identity
    private final CategoryId id;

    private final @Nullable String sourceId;
    private final long version;
    private Content content;

    /**
     * Everything about a category that can change.
     *
     * @param slug the address of the page; whether it is valid and free is for the routing module to say
     * @param parentId null for a category at the top
     * @param position its place among the categories with the same parent
     * @param seoTitle null when the page has no title of its own; the same goes for the description
     */
    public record Content(
            String name,
            String slug,
            @Nullable CategoryId parentId,
            int position,
            @Nullable String seoTitle,
            @Nullable String seoDescription) {

        public Content {
            name = Texts.required(name, "The name", 300, CatalogErrorCode.INVALID_CATEGORY);
            seoTitle = Texts.line(seoTitle, "The SEO title", 300, CatalogErrorCode.INVALID_CATEGORY);
            seoDescription =
                    Texts.text(seoDescription, "The SEO description", 1_000, CatalogErrorCode.INVALID_CATEGORY);
        }
    }

    private Category(CategoryId id, @Nullable String sourceId, Content content, long version) {
        this.id = id;
        this.sourceId = sourceId;
        this.content = checked(id, content);
        this.version = version;
    }

    public static Category create(CategoryId id, @Nullable String sourceId, Content content) {
        return new Category(id, sourceId, content, 0);
    }

    /** A category as it was stored; for the repository. */
    public static Category restore(CategoryId id, @Nullable String sourceId, Content content, long version) {
        return new Category(id, sourceId, content, version);
    }

    /** @return false when it was the same already */
    public boolean edit(Content wanted) {
        checked(id, wanted);
        if (wanted.equals(content)) {
            return false;
        }
        content = wanted;
        return true;
    }

    public CategoryId id() {
        return id;
    }

    public @Nullable String sourceId() {
        return sourceId;
    }

    public Content content() {
        return content;
    }

    public long version() {
        return version;
    }

    @Override
    public String toString() {
        return "Category[id=" + id.value() + "]";
    }

    /** Only the direct loop; one through other categories takes the whole tree to see. */
    private static Content checked(CategoryId id, Content content) {
        if (id.equals(content.parentId())) {
            throw new DomainException(CatalogErrorCode.INVALID_CATEGORY, "A category cannot be inside itself.");
        }
        return content;
    }
}
