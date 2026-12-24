package vn.oks.catalog.application;

/**
 * A page as it is stored.
 *
 * @param revision another one whenever the content is another; no two contents of a product ever share one
 */
public record ProductPage(ProductPageView content, long revision) {}
