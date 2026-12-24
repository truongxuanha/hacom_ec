package vn.oks.catalog.domain;

import org.jmolecules.ddd.annotation.ValueObject;
import vn.oks.shared.text.Texts;

/** A data sheet or manual to download. */
@ValueObject
public record Document(String name, HttpsUrl url) {

    public Document {
        name = Texts.required(name, "The name of a document", 300, CatalogErrorCode.INVALID_PRODUCT);
    }
}
