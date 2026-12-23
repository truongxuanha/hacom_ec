package vn.oks.identity.domain;

import com.github.f4b6a3.uuid.UuidCreator;
import java.util.UUID;
import org.jmolecules.ddd.annotation.ValueObject;

@ValueObject
public record UserId(UUID value) {

    /** UUIDv7: ordered by creation time, which keeps the primary key index compact. */
    public static UserId newId() {
        return new UserId(UuidCreator.getTimeOrderedEpoch());
    }
}
