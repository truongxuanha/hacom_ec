package vn.oks.shared.audit;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * One audited action.
 *
 * @param action what happened, for example {@code user.password-changed}
 * @param entityType the kind of thing it happened to
 * @param entityId which one, or null when there is none
 * @param changes values before and after, ready to be written as JSON; never secrets, hashed or not
 */
public record AuditEntry(
        String action,
        String entityType,
        @Nullable String entityId,
        @Nullable Map<String, @Nullable Object> changes) {

    // Written out in full: the compact form loses the {@code @Nullable} of the map's values for callers.
    public AuditEntry(
            String action,
            String entityType,
            @Nullable String entityId,
            @Nullable Map<String, @Nullable Object> changes) {
        this.action = action;
        this.entityType = entityType;
        this.entityId = entityId;
        // Not Map.copyOf, which refuses the nulls that "before" and "after" often are.
        this.changes = changes == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(changes));
    }
}
