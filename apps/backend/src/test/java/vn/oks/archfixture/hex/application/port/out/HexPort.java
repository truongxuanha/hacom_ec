package vn.oks.archfixture.hex.application.port.out;

import vn.oks.archfixture.hex.domain.HexItem;

/**
 * A secondary port: what the application needs from the outside world.
 */
public interface HexPort {

    HexItem load();
}
