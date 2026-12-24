package vn.oks.media.adapter.out;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import vn.oks.media.MediaProperties;
import vn.oks.media.MediaProperties.Imgproxy;
import vn.oks.media.MediaProperties.Storage;
import vn.oks.media.adapter.out.http.HttpPictureSource;
import vn.oks.media.adapter.out.imgproxy.ImgproxyRenderer;
import vn.oks.media.adapter.out.storage.S3PictureStore;
import vn.oks.media.application.port.out.PictureRenderer;
import vn.oks.media.application.port.out.PictureSource;
import vn.oks.media.application.port.out.PictureStore;
import vn.oks.platform.http.OutgoingHttp;
import vn.oks.platform.security.Secrets;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Reads the settings of the worker. In prod all of them are needed. Elsewhere a port without its settings says that it is not
 * configured. A value that cannot work stops the start anywhere: later it would only show as pictures that never come.
 * Messages name the property and never show its value. Nothing is connected to here.
 */
@Configuration(proxyBeanMethods = false)
@WorkerRole
@EnableConfigurationProperties(MediaProperties.class)
class MediaAdaptersConfiguration {

    private static final String HOSTS = "oks.media.allowed-hosts (OKS_MEDIA_ALLOWED_HOSTS)";
    private static final String ENDPOINT = "oks.media.storage.endpoint (OKS_MEDIA_STORAGE_ENDPOINT)";
    private static final String REGION = "oks.media.storage.region (OKS_MEDIA_STORAGE_REGION)";
    private static final String ACCESS_KEY = "oks.media.storage.access-key (OKS_MEDIA_STORAGE_ACCESS_KEY)";
    private static final String SECRET_KEY = "oks.media.storage.secret-key (OKS_MEDIA_STORAGE_SECRET_KEY)";
    private static final String ORIGINALS = "oks.media.storage.originals-bucket (OKS_MEDIA_STORAGE_ORIGINALS_BUCKET)";
    private static final String PICTURES = "oks.media.storage.pictures-bucket (OKS_MEDIA_STORAGE_PICTURES_BUCKET)";
    private static final String IMGPROXY_URL = "oks.media.imgproxy.url (OKS_MEDIA_IMGPROXY_URL)";
    private static final String IMGPROXY_SECRET = "oks.media.imgproxy.secret (OKS_MEDIA_IMGPROXY_SECRET)";

    /**
     * A name with a dot whose last part starts with a letter, so no IP address and no localhost. It can still be the name of a
     * machine of the internal network: which hosts are safe is up to whoever sets them.
     */
    private static final Pattern HOST = Pattern.compile("(?:[a-z0-9-]+\\.)+[a-z][a-z0-9-]*");

    private static final Pattern REGION_NAME = Pattern.compile("[a-z0-9-]+");
    private static final Pattern BUCKET_NAME = Pattern.compile("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]");
    private static final int MAX_PORT = 65_535;

    private static final Logger log = LoggerFactory.getLogger(MediaAdaptersConfiguration.class);

    /** @param name how messages call it */
    private record Setting(String name, String value) {}

    @Bean
    PictureSource pictureSource(MediaProperties properties, Environment environment) {
        List<String> hosts = properties.allowedHosts().stream()
                .map(host -> host.strip().toLowerCase(Locale.ROOT))
                .filter(Predicate.not(String::isEmpty))
                .distinct()
                .toList();
        require(!isProd(environment) || !hosts.isEmpty(), HOSTS + " must be set in prod");
        require(
                hosts.stream().allMatch(host -> HOST.matcher(host).matches()),
                HOSTS + " must be names such as pictures.example.com, separated by commas");
        requirePositive(properties.connectTimeout(), "oks.media.connect-timeout");
        requirePositive(properties.fetchTimeout(), "oks.media.fetch-timeout");
        return new HttpPictureSource(hosts, properties.connectTimeout(), properties.fetchTimeout());
    }

    @Bean
    PictureStore pictureStore(MediaProperties properties, Environment environment) {
        Storage storage = properties.storage();
        requirePositive(properties.storageTimeout(), "oks.media.storage-timeout");
        if (!isComplete(
                environment,
                new Setting(ENDPOINT, storage.endpoint()),
                new Setting(ACCESS_KEY, storage.accessKey()),
                new Setting(SECRET_KEY, storage.secretKey()),
                new Setting(ORIGINALS, storage.originalsBucket()),
                new Setting(PICTURES, storage.picturesBucket()))) {
            return new NoPictureStore();
        }
        requireOrigin(storage.endpoint(), ENDPOINT);
        require(REGION_NAME.matcher(storage.region()).matches(), REGION + " must be the name of a region, or auto");
        requireToken(storage.accessKey(), ACCESS_KEY);
        requireToken(storage.secretKey(), SECRET_KEY);
        requireBucket(storage.originalsBucket(), ORIGINALS);
        requireBucket(storage.picturesBucket(), PICTURES);
        // The originals would be public with the pictures.
        require(
                !storage.originalsBucket().equals(storage.picturesBucket()),
                ORIGINALS + " and " + PICTURES + " must be two different buckets");
        return new S3PictureStore(storage, properties.connectTimeout(), properties.storageTimeout());
    }

    @Bean
    PictureRenderer pictureRenderer(MediaProperties properties, Environment environment) {
        Imgproxy imgproxy = properties.imgproxy();
        String originals = properties.storage().originalsBucket();
        requirePositive(properties.renderTimeout(), "oks.media.render-timeout");
        if (!isComplete(
                        environment,
                        new Setting(IMGPROXY_URL, imgproxy.url()),
                        new Setting(IMGPROXY_SECRET, imgproxy.secret()))
                // Said by the store already.
                || originals.isBlank()) {
            return new NoPictureRenderer();
        }
        requireOrigin(imgproxy.url(), IMGPROXY_URL);
        require(Secrets.isUsableKey(imgproxy.secret()), IMGPROXY_SECRET + " must " + Secrets.KEY_RULE);
        return new ImgproxyRenderer(
                imgproxy, originals, OutgoingHttp.client(properties.connectTimeout(), properties.renderTimeout()));
    }

    /** Outside prod nothing at all is a choice, and some of it a mistake, which gets a line in the log. */
    private static boolean isComplete(Environment environment, Setting... settings) {
        List<String> missing = List.of(settings).stream()
                .filter(setting -> setting.value().isBlank())
                .map(Setting::name)
                .toList();
        if (missing.isEmpty()) {
            return true;
        }
        String names = missing.stream().collect(Collectors.joining(", "));
        require(!isProd(environment), names + " must be set in prod");
        if (missing.size() < settings.length) {
            log.warn("No pictures are fetched: {} must be set as well", names);
        }
        return false;
    }

    private static boolean isProd(Environment environment) {
        return environment.acceptsProfiles(Profiles.of("prod"));
    }

    private static void requireOrigin(String value, String name) {
        require(
                isOrigin(value),
                name + " must be http(s)://host[:port], without a slash at the end, a path or a user name");
    }

    private static boolean isOrigin(String value) {
        try {
            URI uri = new URI(value);
            return ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                    && uri.getHost() != null
                    && uri.getPort() != 0
                    && uri.getPort() <= MAX_PORT
                    && uri.getRawUserInfo() == null
                    && uri.getRawPath().isEmpty()
                    && uri.getRawQuery() == null
                    && uri.getRawFragment() == null;
        } catch (URISyntaxException e) {
            // Not passed on: its message has the value.
            return false;
        }
    }

    private static void requireToken(String value, String name) {
        require(Secrets.isUsableToken(value), name + " must be visible ASCII without spaces");
    }

    private static void requireBucket(String value, String name) {
        require(
                BUCKET_NAME.matcher(value).matches(),
                name + " must be the name of a bucket: 3 to 63 characters a-z, 0-9, dots and hyphens");
    }

    private static void requirePositive(Duration value, String name) {
        require(value.isPositive(), name + " must be positive");
    }

    private static void require(boolean satisfied, String message) {
        if (!satisfied) {
            throw new IllegalArgumentException(message);
        }
    }
}
