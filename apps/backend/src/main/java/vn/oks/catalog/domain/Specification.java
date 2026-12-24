package vn.oks.catalog.domain;

import org.jmolecules.ddd.annotation.ValueObject;

/** One line of the technical data, such as "Voltage: 220 V". */
@ValueObject
public record Specification(String label, String value) {

    public Specification {
        label = Texts.required(label, "The label of a specification", 200, CatalogErrorCode.INVALID_PRODUCT);
        value = Texts.required(value, "The value of a specification", 2000, CatalogErrorCode.INVALID_PRODUCT);
    }
}
