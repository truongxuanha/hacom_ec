package vn.oks.routing.adapter.in.web;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import vn.oks.routing.EntityType;
import vn.oks.routing.RouteLookup;
import vn.oks.routing.RouteLookup.Route;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** Says what is behind a public address, {@code /<slug>}. */
@RestController
class RouteController {

    private final RouteLookup routes;

    RouteController(RouteLookup routes) {
        this.routes = routes;
    }

    @GetMapping("/api/v1/routes/{slug}")
    RouteResponse route(@PathVariable String slug) {
        Route route = routes.find(slug)
                .orElseThrow(
                        () -> new DomainException(PlatformErrorCode.NOT_FOUND, "There is no page with this slug."));
        return new RouteResponse(route.entity().type(), route.entity().id(), route.slug(), route.moved());
    }

    /**
     * @param slug the current slug, whichever was asked for
     * @param moved whether the slug that was asked for is a former one, so the visitor must be redirected
     */
    record RouteResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) EntityType type,
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) String slug,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean moved) {}
}
