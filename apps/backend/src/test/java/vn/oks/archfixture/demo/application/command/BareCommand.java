package vn.oks.archfixture.demo.application.command;

/**
 * Violates {@code HEXAGONAL_LAYER_PACKAGES_ARE_ANNOTATED}: lives in {@code application.command}, whose package-info does
 * not exist, so jMolecules would silently treat it as unannotated.
 */
public class BareCommand {}
