package vn.oks.archfixture.hex.application.command;

import vn.oks.archfixture.hex.application.port.out.HexPort;
import vn.oks.archfixture.hex.domain.HexItem;

/**
 * Complies with {@code HEXAGONAL}: a use case that reaches the outside world only through a secondary port.
 */
public class PortOnlyCommand {

    private final HexPort port;

    public PortOnlyCommand(HexPort port) {
        this.port = port;
    }

    public HexItem load() {
        return port.load();
    }
}
