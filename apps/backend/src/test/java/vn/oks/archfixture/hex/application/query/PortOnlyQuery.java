package vn.oks.archfixture.hex.application.query;

import vn.oks.archfixture.hex.application.HexView;
import vn.oks.archfixture.hex.application.port.out.HexReadPort;

/**
 * Complies with {@code HEXAGONAL}: a read use case that reaches the outside world only through a secondary port.
 */
public class PortOnlyQuery {

    private final HexReadPort port;

    public PortOnlyQuery(HexReadPort port) {
        this.port = port;
    }

    public HexView find() {
        return port.find();
    }
}
