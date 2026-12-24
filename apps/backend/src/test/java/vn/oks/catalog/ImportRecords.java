package vn.oks.catalog;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vn.oks.catalog.CatalogBatch.BrandRecord;
import vn.oks.catalog.CatalogBatch.CategoryRecord;
import vn.oks.catalog.CatalogBatch.ProductRecord;

/** Makes records for an import: valid ones with nothing optional, which a test then changes as JSON. */
public final class ImportRecords {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ImportRecords() {}

    public static BrandRecord brand(String sourceId, String name) {
        return new BrandRecord(sourceId, name);
    }

    public static CategoryRecord category(String sourceId, Consumer<ObjectNode> change) {
        ObjectNode record = JSON.createObjectNode()
                .put("sourceId", sourceId)
                .put("name", "Category")
                .put("slug", sourceId)
                .put("position", 0);
        change.accept(record);
        return JSON.treeToValue(record, CategoryRecord.class);
    }

    /** A published product; its slug is its source id. */
    public static ProductRecord product(String sourceId, Consumer<ObjectNode> change) {
        ObjectNode record = JSON.createObjectNode()
                .put("sourceId", sourceId)
                .put("name", "Passbox")
                .put("slug", sourceId)
                .put("status", "PUBLISHED");
        for (String list : List.of("categorySourceIds", "specifications", "media", "documents")) {
            record.putArray(list);
        }
        record.putArray("variants").addObject().put("priceVisible", true);
        change.accept(record);
        return JSON.treeToValue(record, ProductRecord.class);
    }

    public static ProductRecord product(String sourceId) {
        return product(sourceId, record -> {});
    }

    public static CatalogBatch products(ProductRecord... products) {
        return new CatalogBatch(List.of(), List.of(), Arrays.asList(products));
    }

    public static CatalogBatch categories(CategoryRecord... categories) {
        return new CatalogBatch(List.of(), Arrays.asList(categories), List.of());
    }

    /** Replaces a member with what this JSON says; single quotes stand for double ones. */
    public static Consumer<ObjectNode> with(String member, String value) {
        return record -> record.set(member, JSON.readTree(value.replace('\'', '"')));
    }
}
