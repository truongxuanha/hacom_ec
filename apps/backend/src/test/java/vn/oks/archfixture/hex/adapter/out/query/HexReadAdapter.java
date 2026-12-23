package vn.oks.archfixture.hex.adapter.out.query;

import vn.oks.archfixture.hex.application.HexView;
import vn.oks.archfixture.hex.application.port.out.HexReadPort;

/**
 * A secondary adapter that implements a read port.
 */
public class HexReadAdapter implements HexReadPort {

    @Override
    public HexView find() {
        return new HexView("data");
    }
}
