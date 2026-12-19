package vn.oks.archfixture.hex.application.command;

import vn.oks.archfixture.hex.adapter.out.persistence.HexRepo;

/**
 * Violates {@code HEXAGONAL}: a use case that depends on a secondary adapter instead of the port.
 */
public class LeakyCommand {

    public HexRepo repo() {
        return new HexRepo();
    }
}
