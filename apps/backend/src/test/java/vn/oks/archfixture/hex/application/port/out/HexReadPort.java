package vn.oks.archfixture.hex.application.port.out;

import vn.oks.archfixture.hex.application.HexView;

/**
 * A secondary port for reads: it returns a read model, not a domain object.
 */
public interface HexReadPort {

    HexView find();
}
