package vn.oks.archfixture.demo.domain;

import vn.oks.archfixture.demo.adapter.out.persistence.Repo;

/**
 * Violates {@code DOMAIN_DOES_NOT_DEPEND_ON_OUTER_LAYERS}: a domain class that depends on an adapter.
 */
public class BadDomainLeak {

    private final Repo repo = new Repo();

    public Repo repo() {
        return repo;
    }
}
