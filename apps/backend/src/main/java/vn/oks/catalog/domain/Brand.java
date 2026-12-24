package vn.oks.catalog.domain;

import org.jmolecules.ddd.annotation.AggregateRoot;
import org.jmolecules.ddd.annotation.Identity;
import org.jspecify.annotations.Nullable;
import vn.oks.shared.text.Texts;

/** The maker of a product. */
@AggregateRoot
public final class Brand {

    @Identity
    private final BrandId id;

    private final @Nullable String sourceId;
    private final long version;
    private String name;

    private Brand(BrandId id, @Nullable String sourceId, String name, long version) {
        this.id = id;
        this.sourceId = sourceId;
        this.name = checked(name);
        this.version = version;
    }

    public static Brand create(BrandId id, @Nullable String sourceId, String name) {
        return new Brand(id, sourceId, name, 0);
    }

    /** A brand as it was stored; for the repository. */
    public static Brand restore(BrandId id, @Nullable String sourceId, String name, long version) {
        return new Brand(id, sourceId, name, version);
    }

    /** @return false when it had that name already */
    public boolean rename(String wanted) {
        String newName = checked(wanted);
        if (newName.equals(name)) {
            return false;
        }
        name = newName;
        return true;
    }

    public BrandId id() {
        return id;
    }

    public @Nullable String sourceId() {
        return sourceId;
    }

    public String name() {
        return name;
    }

    public long version() {
        return version;
    }

    @Override
    public String toString() {
        return "Brand[id=" + id.value() + "]";
    }

    private static String checked(String name) {
        return Texts.required(name, "The name", 200, CatalogErrorCode.INVALID_BRAND);
    }
}
