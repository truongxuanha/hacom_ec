package vn.oks.archfixture.demo.application;

import vn.oks.archfixture.demo.domain.CleanAggregate;

/**
 * Complies with every rule: depends on the domain only.
 */
public class GoodUseCase {

    public CleanAggregate run() {
        return new CleanAggregate("ok");
    }
}
