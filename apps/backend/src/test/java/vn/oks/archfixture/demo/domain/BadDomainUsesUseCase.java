package vn.oks.archfixture.demo.domain;

import vn.oks.archfixture.demo.application.GoodUseCase;

/**
 * Violates {@code DOMAIN_DOES_NOT_DEPEND_ON_OUTER_LAYERS}: a domain class that depends on the application layer.
 */
public class BadDomainUsesUseCase {

    private final GoodUseCase useCase = new GoodUseCase();

    public GoodUseCase useCase() {
        return useCase;
    }
}
