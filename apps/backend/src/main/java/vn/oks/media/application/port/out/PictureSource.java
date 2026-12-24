package vn.oks.media.application.port.out;

import java.io.IOException;
import vn.oks.media.application.RejectedPicture;

/** The servers pictures are taken from. They belong to somebody else. */
public interface PictureSource {

    /** Whether there is a host pictures may be taken from. Without one every address is rejected: ask before claiming. */
    boolean configured();

    /**
     * The file at an address, of 20 MB at most, whatever it is.
     *
     * @throws RejectedPicture when it will never work: the address, or one it redirects to, is not allowed, there is nothing, or
     *     too much
     * @throws IOException when it failed this time, or took too long with every redirect: try it again later. The message can
     *     be stored and shown
     */
    byte[] fetch(String address) throws IOException;
}
