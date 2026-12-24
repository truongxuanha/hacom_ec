package vn.oks.media.adapter.out;

import vn.oks.media.application.port.out.PictureStore;
import vn.oks.media.domain.ContentHash;

/** Without the settings of a storage, outside prod. */
final class NoPictureStore implements PictureStore {

    @Override
    public boolean configured() {
        return false;
    }

    @Override
    public void storeOriginal(ContentHash hash, byte[] content, String mediaType) {
        throw notConfigured();
    }

    @Override
    public void publish(String path, byte[] content, String mediaType) {
        throw notConfigured();
    }

    private static IllegalStateException notConfigured() {
        return new IllegalStateException("oks.media.storage is not set");
    }
}
