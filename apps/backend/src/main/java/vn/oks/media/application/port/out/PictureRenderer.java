package vn.oks.media.application.port.out;

import java.io.IOException;
import vn.oks.media.application.RejectedPicture;
import vn.oks.media.application.UnavailableService;
import vn.oks.media.domain.ContentHash;

/** Makes the sizes of a picture from its stored original. */
public interface PictureRenderer {

    /** JPEG has no transparency; what was transparent becomes white. */
    enum Format {
        AVIF,
        JPEG
    }

    /** Without its settings there is none, and {@link #render} fails: ask before claiming a picture. */
    boolean configured();

    /**
     * The right way up, the first frame only, and without anything the file said about the camera, the place or the author.
     *
     * @param maxWidth a narrower picture keeps its width
     * @throws RejectedPicture when this picture will never work: the file is damaged or has too many pixels. Do not try again
     * @throws IOException when this picture failed this time, which says nothing about the others: try it again later and go
     *     on with the next. The message can be stored and shown
     * @throws UnavailableService when the service, its settings or the storage are at fault: the next picture would fail as
     *     well, so stop
     */
    Rendered render(ContentHash original, int maxWidth, Format format) throws IOException;

    /** @param width of this file, which is not always the one that was asked for; so is the height */
    @SuppressWarnings("ArrayRecordComponent") // a result that is handed on once and never compared
    record Rendered(byte[] content, int width, int height) {}
}
