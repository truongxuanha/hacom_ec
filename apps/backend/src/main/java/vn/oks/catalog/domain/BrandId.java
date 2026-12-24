package vn.oks.catalog.domain;

import com.github.f4b6a3.uuid.UuidCreator;
import java.util.UUID;
import org.jmolecules.ddd.annotation.ValueObject;

@ValueObject
public record BrandId(UUID value) {

    /** UUIDv7: ordered by creation time, which keeps the primary key index compact. */
    public static BrandId newId() {
        return new BrandId(UuidCreator.getTimeOrderedEpoch());
    }
}
