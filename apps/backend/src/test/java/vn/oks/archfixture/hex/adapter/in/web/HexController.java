package vn.oks.archfixture.hex.adapter.in.web;

import vn.oks.archfixture.hex.application.command.PortOnlyCommand;
import vn.oks.archfixture.hex.application.query.PortOnlyQuery;

/**
 * Complies with {@code HEXAGONAL}: a primary adapter that calls primary ports.
 */
public class HexController {

    private final PortOnlyCommand command;
    private final PortOnlyQuery query;

    public HexController(PortOnlyCommand command, PortOnlyQuery query) {
        this.command = command;
        this.query = query;
    }

    public String handle() {
        return command.load().name() + query.find().name();
    }
}
