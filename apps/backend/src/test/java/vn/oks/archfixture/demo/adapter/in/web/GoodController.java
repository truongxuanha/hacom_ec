package vn.oks.archfixture.demo.adapter.in.web;

import vn.oks.archfixture.demo.application.GoodUseCase;

/**
 * Complies with every rule: constructor injection, calls the application layer only.
 */
public class GoodController {

    private final GoodUseCase useCase;

    public GoodController(GoodUseCase useCase) {
        this.useCase = useCase;
    }

    public String handle() {
        return useCase.run().name();
    }
}
