package vn.oks.routing;

import java.util.UUID;

/** The entity behind a page. */
public record EntityRef(EntityType type, UUID id) {}
