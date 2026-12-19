package vn.oks.archfixture.demo.adapter.in.web;

import vn.oks.archfixture.demo.adapter.out.persistence.Repo;

/**
 * Violates {@code WEB_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS}: a web adapter that calls an outbound adapter directly.
 */
public class BadController {

    private final Repo repo;

    public BadController(Repo repo) {
        this.repo = repo;
    }

    public Repo repo() {
        return repo;
    }
}
