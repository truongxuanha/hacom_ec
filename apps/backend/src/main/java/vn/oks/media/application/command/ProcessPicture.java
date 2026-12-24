package vn.oks.media.application.command;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import vn.oks.media.SapoPictures;
import vn.oks.media.application.RejectedPicture;
import vn.oks.media.application.UnavailableService;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.media.application.port.out.PictureRenderer;
import vn.oks.media.application.port.out.PictureRenderer.Format;
import vn.oks.media.application.port.out.PictureRenderer.Rendered;
import vn.oks.media.application.port.out.PictureSource;
import vn.oks.media.application.port.out.PictureStore;
import vn.oks.media.domain.Asset;
import vn.oks.media.domain.ContentHash;
import vn.oks.media.domain.ImageHeader;
import vn.oks.media.domain.PictureWidths;
import vn.oks.platform.security.Sha256;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Brings one picture into our storage, in every size. Doing it again is harmless: the names of the files come from the content.
 * <p>
 * Not transactional, on purpose: it waits for other servers and must not hold a database connection meanwhile.
 */
@Service
@WorkerRole
class ProcessPicture {

    private static final long MAX_PIXELS = 50_000_000;
    private static final int WIDEST_AVIF = 1280;
    private static final int WIDEST_JPEG = 1200;

    private final PictureSource source;
    private final PictureStore store;
    private final PictureRenderer renderer;
    private final PictureQueue queue;

    ProcessPicture(PictureSource source, PictureStore store, PictureRenderer renderer, PictureQueue queue) {
        this.source = source;
        this.store = store;
        this.renderer = renderer;
        this.queue = queue;
    }

    /** A file that is one of the accepted types and not too large. */
    @SuppressWarnings("ArrayRecordComponent") // never compared
    private record Original(byte[] content, ContentHash hash, String mediaType) {}

    /**
     * @return the picture, with every one of its files stored
     * @throws RejectedPicture when it will never work
     * @throws IOException when it failed this time
     * @throws UnavailableService when the next picture would fail as well
     */
    Asset execute(String address) throws IOException {
        Original original = fetch(address);
        Optional<Asset> known = queue.asset(original.hash());
        return known.isPresent() ? known.get() : store(original);
    }

    /**
     * A rejected address leads to the next one. Of the last one the rejection counts: it is the address the picture was
     * registered with, and so the one next to the reason in a report.
     */
    private Original fetch(String address) throws IOException {
        List<String> candidates = SapoPictures.candidates(address);
        for (String better : candidates.subList(0, candidates.size() - 1)) {
            try {
                return accepted(source.fetch(better));
            } catch (RejectedPicture e) {
                // Expected: Sapo does not have the original of every size it made.
            }
        }
        return accepted(source.fetch(candidates.getLast()));
    }

    private static Original accepted(byte[] file) {
        ImageHeader header = ImageHeader.read(file)
                .orElseThrow(() -> new RejectedPicture("The file is not a JPEG, PNG, WebP or GIF picture"));
        // A header can claim sizes whose product does not fit into an int.
        if ((long) header.width() * header.height() > MAX_PIXELS) {
            throw new RejectedPicture("The picture has more than 50 million pixels");
        }
        return new Original(
                file, new ContentHash(Sha256.hex(file)), header.type().mediaType());
    }

    private Asset store(Original original) throws IOException {
        ContentHash hash = original.hash();
        store.storeOriginal(hash, original.content(), original.mediaType());
        Rendered jpeg = publish(hash, WIDEST_JPEG, Format.JPEG);
        // Its size is the one of the picture: the header does not say which way up the picture is.
        Rendered widest = publish(hash, WIDEST_AVIF, Format.AVIF);
        List<Integer> widths = new ArrayList<>();
        for (int width : PictureWidths.of(widest.width())) {
            widths.add(
                    width == widest.width()
                            ? width
                            : publish(hash, width, Format.AVIF).width());
        }
        return new Asset(hash, widest.width(), widest.height(), widths, jpeg.width());
    }

    private Rendered publish(ContentHash hash, int maxWidth, Format format) throws IOException {
        Rendered picture = renderer.render(hash, maxWidth, format);
        String name = "i/" + hash + "/" + picture.width();
        switch (format) {
            case AVIF -> store.publish(name + ".avif", picture.content(), "image/avif");
            case JPEG -> store.publish(name + ".jpg", picture.content(), "image/jpeg");
        }
        return picture;
    }
}
