package vn.oks.archfixture.hex.adapter.out.persistence;

import vn.oks.archfixture.hex.application.port.out.HexPort;
import vn.oks.archfixture.hex.domain.HexItem;

/**
 * A secondary adapter that implements a port; {@code LeakyCommand} bypasses the port and uses it directly.
 */
public class HexRepo implements HexPort {

    @Override
    public HexItem load() {
        return new HexItem("data");
    }
}
