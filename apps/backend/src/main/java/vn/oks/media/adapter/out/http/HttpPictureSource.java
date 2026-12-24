package vn.oks.media.adapter.out.http;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Collection;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClientException;
import vn.oks.media.application.RejectedPicture;
import vn.oks.media.application.port.out.PictureSource;
import vn.oks.platform.http.OutgoingHttp;

/**
 * Fetches over https from the hosts in the settings and from nowhere else, wherever an address comes from: whoever can enter
 * the address of a picture must not be able to send requests into the internal network.
 */
public final class HttpPictureSource implements PictureSource {

    private static final int MAX_BYTES = 20 * 1024 * 1024;
    private static final int MAX_REDIRECTS = 3;

    private static final int OK = 200;
    private static final int NOT_FOUND = 404;
    private static final int GONE = 410;
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);

    /** What we accept, or a CDN may answer with another type it thinks is better. */
    private static final MediaType[] ACCEPTED = {
        MediaType.IMAGE_JPEG, MediaType.IMAGE_PNG, MediaType.parseMediaType("image/webp"), MediaType.IMAGE_GIF
    };

    private final HttpClient connections;
    private final Set<String> origins;
    private final Duration timeout;

    /**
     * @param hosts names in lower case, without a port
     * @param timeout for one call of {@link #fetch}, with every redirect and the file itself
     */
    public HttpPictureSource(Collection<String> hosts, Duration connectTimeout, Duration timeout) {
        this(
                OutgoingHttp.connections(connectTimeout),
                hosts.stream().map(host -> "https://" + host).collect(Collectors.toUnmodifiableSet()),
                timeout);
    }

    /**
     * For tests, whose servers have another port and no certificate.
     *
     * @param origins scheme and host in lower case, and the port unless it is the one of https
     */
    HttpPictureSource(HttpClient connections, Set<String> origins, Duration timeout) {
        this.connections = connections;
        this.origins = Set.copyOf(origins);
        this.timeout = timeout;
    }

    @Override
    public boolean configured() {
        return !origins.isEmpty();
    }

    @Override
    public byte[] fetch(String address) throws IOException {
        long start = System.nanoTime();
        URI next = allowed(null, address);
        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            Duration left = timeout.minusNanos(System.nanoTime() - start);
            if (!left.isPositive()) {
                throw new IOException("no file in time, only redirects");
            }
            Answer answer = ask(next, left);
            if (answer.location().isEmpty()) {
                return answer.file();
            }
            next = allowed(next, answer.location());
        }
        throw new RejectedPicture("There are more than " + MAX_REDIRECTS + " redirects");
    }

    /**
     * The address, when a request may go there.
     *
     * @param from what redirected there; null for the first address
     */
    private URI allowed(@Nullable URI from, String address) {
        try {
            URI uri = new URI(address);
            URI target = from == null ? uri : from.resolve(uri);
            if (target.getRawUserInfo() == null && origins.contains(origin(target))) {
                // Letters with accents in the form a request can carry.
                return new URI(target.toASCIIString());
            }
        } catch (URISyntaxException e) {
            // Rejected like the others. Its message has the address, which may hold a password.
        }
        throw new RejectedPicture((from == null ? "The address" : "The address it redirects to")
                + " is not one of an allowed host over https, without another port or a user name");
    }

    /** What the browser calls the origin. No other way of writing one is in the set, and so none is allowed. */
    private static String origin(URI uri) {
        String origin = (uri.getScheme() + "://" + uri.getHost()).toLowerCase(Locale.ROOT);
        boolean usualPort = uri.getPort() == -1 || (uri.getPort() == 443 && "https".equalsIgnoreCase(uri.getScheme()));
        return usualPort ? origin : origin + ":" + uri.getPort();
    }

    private Answer ask(URI uri, Duration limit) throws IOException {
        try {
            return Objects.requireNonNull(OutgoingHttp.client(connections, limit)
                    .get()
                    .uri(uri)
                    .accept(ACCEPTED)
                    .exchange((request, response) -> read(response)));
        } catch (RestClientException e) {
            if (e.getCause() instanceof UnexpectedStatus unexpected) {
                throw unexpected;
            }
            throw new IOException(OutgoingHttp.reason(e));
        }
    }

    private static Answer read(ClientHttpResponse response) throws IOException {
        // Closed here, which ends the connection: the client would first read the rest, however long it is.
        try (InputStream body = response.getBody()) {
            int status = response.getStatusCode().value();
            if (status == NOT_FOUND || status == GONE) {
                throw new RejectedPicture("There is no picture at this address (status " + status + ")");
            }
            String location = response.getHeaders().getFirst(HttpHeaders.LOCATION);
            if (REDIRECTS.contains(status) && location != null && !location.isEmpty()) {
                return new Answer(location, new byte[0]);
            }
            if (status != OK) {
                throw new UnexpectedStatus(status);
            }
            if (response.getHeaders().getContentLength() > MAX_BYTES) {
                throw tooLarge();
            }
            byte[] file = body.readNBytes(MAX_BYTES + 1);
            if (file.length > MAX_BYTES) {
                throw tooLarge();
            }
            return new Answer("", file);
        }
    }

    private static RejectedPicture tooLarge() {
        return new RejectedPicture("The file is larger than 20 MB");
    }

    /** @param location where the file is instead; empty when this is the file */
    @SuppressWarnings("ArrayRecordComponent") // never compared
    private record Answer(String location, byte[] file) {}

    private static final class UnexpectedStatus extends IOException {

        private static final long serialVersionUID = 1L;

        UnexpectedStatus(int status) {
            super("status " + status);
        }
    }
}
