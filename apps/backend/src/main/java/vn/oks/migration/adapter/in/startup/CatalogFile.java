package vn.oks.migration.adapter.in.startup;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import tools.jackson.core.JacksonException;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vn.oks.catalog.CatalogBatch.BrandRecord;
import vn.oks.catalog.CatalogBatch.CategoryRecord;
import vn.oks.catalog.CatalogBatch.ProductRecord;

/**
 * The content of an import file; the README describes the format.
 * <p>
 * The form of the file is taken strictly and as a whole: every member has to be there, null or empty when there is nothing to
 * say, and none may be there that is not known. A misspelt or forgotten member would empty that field of every product. Only
 * the two SEO texts of a category may be missing, which is the same as null: files of this version were made before there were
 * any. What the members say is judged for each record on its own, by the catalog module.
 */
record CatalogFile(
        int formatVersion, List<BrandRecord> brands, List<CategoryRecord> categories, List<ProductRecord> products) {

    private static final int FORMAT_VERSION = 1;

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(
                    DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .build();

    CatalogFile {
        brands = complete("brands", brands);
        categories = complete("categories", categories);
        products = complete("products", products);
    }

    /** @throws IllegalStateException when it is no catalogue file of the known format; the message says why */
    static CatalogFile read(Path path) {
        try {
            JsonNode content = JSON.readTree(path.toFile());
            JsonNode version = content.path("formatVersion");
            if (!version.isInt() || version.intValue() != FORMAT_VERSION) {
                throw new IllegalStateException("The catalogue file " + path + " has the formatVersion " + version
                        + "; only " + FORMAT_VERSION + " is known");
            }
            content.path("categories").forEach(CatalogFile::completeSeoTexts);
            return JSON.treeToValue(content, CatalogFile.class);
        } catch (JacksonException e) {
            TokenStreamLocation place = e.getLocation();
            String line = place == null || place.getLineNr() < 1 ? "" : " (line " + place.getLineNr() + ")";
            throw new IllegalStateException(
                    "The catalogue file " + path + " is not valid" + line + ": " + e.getMessage(), e);
        }
    }

    private static void completeSeoTexts(JsonNode category) {
        if (category instanceof ObjectNode members) {
            for (String member : List.of("seoTitle", "seoDescription")) {
                if (!members.has(member)) {
                    members.putNull(member);
                }
            }
        }
    }

    private static <T> List<T> complete(String member, List<T> records) {
        if (records == null || records.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(member + " has to be a list without null");
        }
        return List.copyOf(records);
    }
}
