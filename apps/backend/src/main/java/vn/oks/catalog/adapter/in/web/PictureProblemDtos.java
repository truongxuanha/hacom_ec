package vn.oks.catalog.adapter.in.web;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.UUID;

/** The JSON of the report on pictures. */
public final class PictureProblemDtos {

    private PictureProblemDtos() {}

    /**
     * A picture that could not be brought into our storage.
     *
     * @param rejected true when it is not tried again; otherwise the next attempt may still succeed
     * @param products those that have it, drafts included
     */
    public record PictureProblemResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceUrl,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean rejected,
            @Schema(requiredMode = RequiredMode.REQUIRED) int attempts,
            @Schema(requiredMode = RequiredMode.REQUIRED) String reason,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ProductWithPictureResponse> products) {}

    public record ProductWithPictureResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String slug) {}
}
