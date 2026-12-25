package vn.oks.catalog.application;

/** The orders a list of products comes in. Every one is complete: no two products share a place. */
public enum ProductOrder {
    /** By the time the product was made. */
    NEWEST,
    /** By the rules for Vietnamese. */
    NAME_ASC,
    /** The exact reverse of {@link #NAME_ASC}, products of the same name included. */
    NAME_DESC
}
