package vn.oks.archfixture.nullcheck.unmarked;

/**
 * Violates {@code PACKAGES_ARE_NULL_MARKED}: the package has no {@code package-info} with {@code @NullMarked}, so NullAway
 * (which only checks null-marked code) would silently skip this class.
 */
public class Unchecked {}
