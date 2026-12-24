package vn.oks.media.application.port.out;

import vn.oks.media.application.UnavailableService;
import vn.oks.media.domain.ContentHash;

/** Where the files are kept. Storing one again replaces it with the same content, which does no harm. */
public interface PictureStore {

    /** Without the settings of a storage there is none, and the other methods fail: ask before claiming a picture. */
    boolean configured();

    /**
     * Keeps the file as it was fetched, out of reach of the public.
     *
     * @throws UnavailableService when it is not stored
     */
    void storeOriginal(ContentHash hash, byte[] content, String mediaType);

    /**
     * Keeps a file the public can fetch, and may keep for a year.
     *
     * @param path below the public address: {@code i/<hash>/<width>.avif}
     * @throws UnavailableService when it is not stored
     */
    void publish(String path, byte[] content, String mediaType);
}
