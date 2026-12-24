package vn.oks.migration;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the migration module ({@code oks.migration.*}).
 *
 * @param catalogFile file the worker imports when it starts, or null for none; an empty value counts as not set, because
 *     deployment tools pass a variable that is not set as an empty one. A text, because Spring looks for a {@code Path}
 *     inside the web application first, and refuses one that starts with {@code ..}
 */
@ConfigurationProperties("oks.migration")
public record MigrationProperties(@Nullable String catalogFile) {

    public MigrationProperties {
        catalogFile = catalogFile == null || catalogFile.isBlank() ? null : catalogFile;
    }
}
