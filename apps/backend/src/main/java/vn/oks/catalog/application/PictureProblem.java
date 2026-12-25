package vn.oks.catalog.application;

import java.util.List;
import java.util.UUID;

/**
 * A picture that could not be brought into our storage, so that products show it from where it came.
 *
 * @param rejected true when it is not tried again; otherwise the next attempt may still succeed
 * @param products those that have it, drafts included, never empty
 */
public record PictureProblem(
        String sourceUrl, boolean rejected, int attempts, String reason, List<ProductWithPicture> products) {

    public PictureProblem {
        products = List.copyOf(products);
    }

    public record ProductWithPicture(UUID id, String name, String slug) {}
}
