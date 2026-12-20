package vn.oks.shared.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class AuditEntryTests {

    /** "Before" and "after" are often null, and the record is written later than it is built. */
    @Test
    void keepsItsOwnCopyOfTheChangesNullValuesIncluded() {
        Map<String, @Nullable Object> changes = new LinkedHashMap<>();
        changes.put("enabled", false);
        changes.put("lastLoginAt", null);

        AuditEntry audited = new AuditEntry("user.disabled", "user", "42", changes);
        changes.put("later", "x");

        assertThat(audited.changes()).containsExactly(entry("enabled", false), entry("lastLoginAt", null));
        assertThatThrownBy(() -> Objects.requireNonNull(audited.changes()).put("other", "y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void anActionMayChangeNothingAndNameNoEntity() {
        AuditEntry audited = new AuditEntry("user.logged-out", "user", null, null);

        assertThat(audited.entityId()).isNull();
        assertThat(audited.changes()).isNull();
    }
}
