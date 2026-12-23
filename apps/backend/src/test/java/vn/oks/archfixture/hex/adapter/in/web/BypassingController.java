package vn.oks.archfixture.hex.adapter.in.web;

import vn.oks.archfixture.hex.application.port.out.HexPort;

/**
 * Violates {@code HEXAGONAL} and nothing else: a primary adapter that uses a secondary port directly instead of going
 * through a use case. No other rule sees it (it is not in {@code application}, and it touches no adapter).
 */
public class BypassingController {

    private final HexPort port;

    public BypassingController(HexPort port) {
        this.port = port;
    }

    public String handle() {
        return port.load().name();
    }
}
