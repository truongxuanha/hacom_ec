package vn.oks.media.application;

/** A picture that will not work, however often it is tried. */
public class RejectedPicture extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** @param reason is stored and shown to administrators */
    public RejectedPicture(String reason) {
        super(reason);
    }
}
