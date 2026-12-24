package vn.oks.media.application;

/**
 * The object storage or imgproxy does not do its work. That is not the fault of one picture: the next one would fail as well.
 */
public class UnavailableService extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Takes no cause: those of the clients may quote what was sent.
     *
     * @param message is stored and shown to administrators
     */
    public UnavailableService(String message) {
        super(message);
    }
}
