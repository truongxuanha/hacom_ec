package vn.oks.archfixture.demo.application;

import vn.oks.archfixture.demo.adapter.out.persistence.Repo;

/**
 * Violates {@code APPLICATION_IS_ADAPTER_AND_FRAMEWORK_FREE}: an application class that depends on an adapter.
 */
public class BadUseCase {

    private final Repo repo;

    public BadUseCase(Repo repo) {
        this.repo = repo;
    }

    public Repo repo() {
        return repo;
    }
}
