package vn.oks.media;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import vn.oks.platform.security.Secrets;

/**
 * Settings of the media module ({@code oks.media.*}), as they were given. They are checked where they are used and not by
 * constraints here: Spring Boot prints a property that breaks one, with its value. Only the worker uses anything but the
 * public address.
 * <p>
 * The time limits belong together. A worker has a picture for five minutes (300 seconds), and one picture takes up to 2 fetches,
 * because it can have two addresses to try, 7 renderings and 8 writes: with every one of them at its limit that is
 * 2 x 30 + 7 x 20 + 8 x 10 = 280 seconds. imgproxy has limits of its own, IMGPROXY_DOWNLOAD_TIMEOUT and IMGPROXY_TIMEOUT:
 * keep them just below {@code renderTimeout}, as in docker-compose.yml, or a slow picture gets less time than it says here.
 *
 * @param publicBaseUrl the address the stored pictures are served at; empty when there is none
 * @param allowedHosts the only ones pictures are fetched from, always over https
 * @param connectTimeout for all of them, and part of the limits below
 * @param fetchTimeout for one address a picture is taken from, with every redirect and the file itself
 * @param renderTimeout for one size of a picture
 * @param storageTimeout for storing one file, with every attempt it takes
 * @param retryRejected whether every worker that starts puts the rejected pictures back into the queue, once. An object,
 *     because deployment tools pass a variable that is not set as an empty one, which is none of the values of a primitive
 */
@ConfigurationProperties("oks.media")
public record MediaProperties(
        @DefaultValue("") String publicBaseUrl,
        @DefaultValue List<String> allowedHosts,
        @DefaultValue Storage storage,
        @DefaultValue Imgproxy imgproxy,
        @DefaultValue("2s") Duration connectTimeout,
        @DefaultValue("30s") Duration fetchTimeout,
        @DefaultValue("20s") Duration renderTimeout,
        @DefaultValue("10s") Duration storageTimeout,
        @DefaultValue("false") Boolean retryRejected) {

    /**
     * An object storage that speaks the S3 protocol.
     *
     * @param originalsBucket for the files as they were fetched; not public
     * @param picturesBucket for what is served at the public address
     */
    public record Storage(
            @DefaultValue("") String endpoint,
            @DefaultValue("auto") String region,
            @DefaultValue("") String accessKey,
            @DefaultValue("") String secretKey,
            @DefaultValue("") String originalsBucket,
            @DefaultValue("") String picturesBucket) {

        /** Without the keys, and without the address, which may hold a password when it is wrong. */
        @Override
        public String toString() {
            return "Storage[endpoint=" + Secrets.masked(endpoint) + ", region=" + region + ", accessKey="
                    + Secrets.masked(accessKey) + ", secretKey=" + Secrets.masked(secretKey) + ", originalsBucket="
                    + originalsBucket + ", picturesBucket=" + picturesBucket + "]";
        }
    }

    /** @param secret what imgproxy asks for before it does anything; it has the same one */
    public record Imgproxy(
            @DefaultValue("") String url, @DefaultValue("") String secret) {

        @Override
        public String toString() {
            return "Imgproxy[url=" + Secrets.masked(url) + ", secret=" + Secrets.masked(secret) + "]";
        }
    }

    /** Without the address, which may hold a password when it is wrong. */
    @Override
    public String toString() {
        return "MediaProperties[publicBaseUrl=" + Secrets.masked(publicBaseUrl) + ", allowedHosts="
                + allowedHosts.size()
                + ", storage=" + storage + ", imgproxy=" + imgproxy + ", connectTimeout=" + connectTimeout
                + ", fetchTimeout=" + fetchTimeout + ", renderTimeout=" + renderTimeout + ", storageTimeout="
                + storageTimeout + ", retryRejected=" + retryRejected + "]";
    }
}
