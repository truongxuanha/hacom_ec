package vn.oks.media.adapter.out;

import vn.oks.media.application.port.out.PictureRenderer;
import vn.oks.media.domain.ContentHash;

/** Without the settings of imgproxy, outside prod. */
final class NoPictureRenderer implements PictureRenderer {

    @Override
    public boolean configured() {
        return false;
    }

    @Override
    public Rendered render(ContentHash original, int maxWidth, Format format) {
        throw new IllegalStateException("oks.media.imgproxy is not set");
    }
}
