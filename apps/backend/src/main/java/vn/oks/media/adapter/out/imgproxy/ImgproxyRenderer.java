package vn.oks.media.adapter.out.imgproxy;

import java.io.IOException;
import java.net.URI;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.oks.media.MediaProperties.Imgproxy;
import vn.oks.media.application.RejectedPicture;
import vn.oks.media.application.UnavailableService;
import vn.oks.media.application.port.out.PictureRenderer;
import vn.oks.media.domain.ContentHash;
import vn.oks.platform.http.OutgoingHttp;

/**
 * imgproxy takes the original from the object storage itself.
 *
 * @see <a href="https://docs.imgproxy.net/usage/processing">the options</a>
 */
public final class ImgproxyRenderer implements PictureRenderer {

    /**
     * In this order: as wide as asked for and as high as that makes it, never larger than the original ({@code rs}), turned as
     * the file says ({@code ar}), without what the file says ({@code sm}), not even the author ({@code kcr}), and without its
     * colour profile, which is applied before ({@code scp}).
     */
    private static final String OPTIONS = "rs:fit:%d:0:0/ar:1/sm:1/kcr:0/scp:1";

    private static final String WHITE_BACKGROUND = "/bg:ffffff";

    private static final int OK = 200;

    /** The file cannot be read, or has more pixels than imgproxy is set to accept. */
    private static final int UNPROCESSABLE = 422;

    /**
     * imgproxy failed while it loaded the file: PNG and WebP files that are damaged near the beginning get this instead of 422.
     * When the storage is down, or a key is wrong, the status is another one (measured with v4.0.28: 504, 404, 403).
     */
    private static final int FAILED_ON_THE_FILE = 500;

    private final String url;
    private final String secret;
    private final String originalsBucket;
    private final RestClient http;

    public ImgproxyRenderer(Imgproxy settings, String originalsBucket, RestClient http) {
        this.url = settings.url();
        this.secret = settings.secret();
        this.originalsBucket = originalsBucket;
        this.http = http;
    }

    @Override
    public boolean configured() {
        return true;
    }

    @Override
    public Rendered render(ContentHash original, int maxWidth, Format format) throws IOException {
        String options = OPTIONS.formatted(maxWidth) + (format == Format.JPEG ? WHITE_BACKGROUND : "");
        String extension = switch (format) {
            case AVIF -> "avif";
            case JPEG -> "jpg";
        };
        URI address = URI.create(
                url + "/unsafe/" + options + "/plain/s3://" + originalsBucket + "/" + original + "@" + extension);
        try {
            return Objects.requireNonNull(http.get()
                    .uri(address)
                    .headers(headers -> headers.setBearerAuth(secret))
                    .exchange((request, response) -> read(response)));
        } catch (RestClientException e) {
            if (e.getCause() instanceof FailedOnTheFile failure) {
                throw failure;
            }
            throw new UnavailableService("imgproxy: " + OutgoingHttp.reason(e));
        }
    }

    private static Rendered read(ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        if (status == UNPROCESSABLE) {
            throw new RejectedPicture("The file is damaged, or has too many pixels");
        }
        if (status == FAILED_ON_THE_FILE) {
            throw new FailedOnTheFile();
        }
        if (status != OK) {
            throw new UnavailableService("imgproxy: status " + status);
        }
        HttpHeaders headers = response.getHeaders();
        int width = size(headers.getFirst("X-Result-Width"));
        int height = size(headers.getFirst("X-Result-Height"));
        return new Rendered(response.getBody().readAllBytes(), width, height);
    }

    private static int size(@Nullable String header) {
        try {
            int size = Integer.parseInt(Objects.requireNonNullElse(header, ""));
            if (size > 0) {
                return size;
            }
        } catch (NumberFormatException e) {
            // Said below, as for a header that is missing.
        }
        throw new UnavailableService(
                "imgproxy: does not say how large the result is; IMGPROXY_ENABLE_DEBUG_HEADERS must be true");
    }

    private static final class FailedOnTheFile extends IOException {

        private static final long serialVersionUID = 1L;

        FailedOnTheFile() {
            super("imgproxy: status " + FAILED_ON_THE_FILE);
        }
    }
}
