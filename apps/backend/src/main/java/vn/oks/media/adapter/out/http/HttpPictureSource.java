package vn.oks.media.adapter.out.http;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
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

    /**
     * WebP is accepted and not named here: the CDN of Sapo takes the name as leave to answer, at times, with a WebP file it has
     * made itself, smaller and of less quality, in place of the original that is to be kept.
     */
    private static final MediaType[] ACCEPTED = {
        MediaType.IMAGE_JPEG, MediaType.IMAGE_PNG, MediaType.IMAGE_GIF, MediaType.parseMediaType("*/*;q=0.1")
    };

    private static final Pattern ESCAPE = Pattern.compile("%[0-9A-Fa-f]{2}");
    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    private final HttpClient connections;
    private final Set<String> origins;
    private final Duration timeout;
    private final LongSupplier nanoTime;

    /**
     * @param hosts names in lower case, without a port
     * @param timeout for one call of {@link #fetch}, with every redirect and the file itself
     */
    public HttpPictureSource(Collection<String> hosts, Duration connectTimeout, Duration timeout) {
        this(
                OutgoingHttp.connections(connectTimeout),
                hosts.stream().map(host -> "https://" + host).collect(Collectors.toUnmodifiableSet()),
                timeout,
                System::nanoTime);
    }

    /**
     * For tests, whose servers have another port and no certificate.
     *
     * @param origins scheme and host in lower case, and the port unless it is the one of https
     * @param nanoTime as {@link System#nanoTime}
     */
    HttpPictureSource(HttpClient connections, Set<String> origins, Duration timeout, LongSupplier nanoTime) {
        this.connections = connections;
        this.origins = Set.copyOf(origins);
        this.timeout = timeout;
        this.nanoTime = nanoTime;
    }

    @Override
    public boolean configured() {
        return !origins.isEmpty();
    }

    @Override
    public byte[] fetch(String address) throws IOException {
        long start = nanoTime.getAsLong();
        URI next = allowed(null, address);
        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            Duration left = timeout.minusNanos(nanoTime.getAsLong() - start);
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
        String name = from == null ? "The address" : "The address it redirects to";
        URI target;
        try {
            // Encoded first, and then looked at: what is checked is what the request goes to.
            String reference = encoded(address);
            target = from == null ? new URI(reference) : resolved(from, reference);
        } catch (URISyntaxException e) {
            // Its message is not passed on: it has the address, which may hold a password.
            throw new RejectedPicture(name + " cannot be read as one");
        }
        if (target.getRawUserInfo() != null || !origins.contains(origin(target))) {
            throw new RejectedPicture(
                    name + " is not one of an allowed host over https, without another port or a user name");
        }
        return target;
    }

    /**
     * Without spaces around it and without a fragment, which is not sent, and with everything encoded that an address may not
     * hold. A browser does the same, so there are pages with such addresses. A host is not made valid by this: one with a
     * percent sign is none.
     */
    private static String encoded(String address) {
        String text = address.strip();
        int fragment = text.indexOf('#');
        if (fragment >= 0) {
            text = text.substring(0, fragment);
        }
        int query = text.indexOf('?');
        StringBuilder encoded = new StringBuilder(text.length());
        for (int at = 0; at < text.length(); at += Character.charCount(text.codePointAt(at))) {
            int letter = text.codePointAt(at);
            boolean inPath = query < 0 || at < query;
            boolean allowed = letter > ' '
                    && letter < 0x7f
                    && "\"<>\\^`{|}".indexOf(letter) < 0
                    && !(inPath && (letter == '[' || letter == ']'))
                    && !(letter == '%'
                            && !ESCAPE.matcher(text).region(at, text.length()).lookingAt());
            if (allowed) {
                encoded.append((char) letter);
            } else {
                for (byte part : Character.toString(letter).getBytes(UTF_8)) {
                    encoded.append('%').append(HEX.toHexDigits(part));
                }
            }
        }
        return encoded.toString();
    }

    /** As browsers do it. {@link URI#resolve} takes the name of the file away when the reference is only a query. */
    private static URI resolved(URI from, String reference) throws URISyntaxException {
        if (reference.isEmpty()) {
            return from;
        }
        if (reference.startsWith("?")) {
            String base = from.toString();
            int query = base.indexOf('?');
            return new URI((query < 0 ? base : base.substring(0, query)) + reference);
        }
        return from.resolve(new URI(reference));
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
        } catch (RejectedPicture e) {
            throw e;
        } catch (RestClientException e) {
            if (e.getCause() instanceof UnexpectedStatus unexpected) {
                throw unexpected;
            }
            throw new IOException(OutgoingHttp.reason(e));
        } catch (RuntimeException e) {
            // The client throws whatever it comes across in a malformed answer, and quotes it: neither is passed on.
            throw new IOException("no answer (" + e.getClass().getSimpleName() + ")");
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
                // The client reads one character from each byte.
                return new Answer(new String(location.getBytes(ISO_8859_1), UTF_8), new byte[0]);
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
