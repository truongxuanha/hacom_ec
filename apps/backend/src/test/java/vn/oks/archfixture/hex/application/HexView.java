package vn.oks.archfixture.hex.application;

/**
 * A read model returned by query use cases and read ports. It sits in the unmarked application root package: ports and
 * outbound adapters may not depend on the {@code command}/{@code query} packages, so a type they share cannot live there.
 */
public record HexView(String name) {}
