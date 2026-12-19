package vn.oks.archfixture.hex.application.query;

/**
 * A read model declared in the {@code @PrimaryPort} package {@code application.query}, where a secondary port may not
 * reach it. Shared types belong in {@code domain} or the {@code application} root instead.
 */
public record MisplacedView(String name) {}
