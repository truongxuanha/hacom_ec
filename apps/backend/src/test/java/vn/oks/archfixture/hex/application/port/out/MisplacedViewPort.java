package vn.oks.archfixture.hex.application.port.out;

import vn.oks.archfixture.hex.application.query.MisplacedView;

/**
 * Violates {@code HEXAGONAL} and nothing else: a secondary port that returns a type declared in a primary-port package.
 */
public interface MisplacedViewPort {

    MisplacedView find();
}
