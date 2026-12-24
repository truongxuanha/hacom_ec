package vn.oks.media.adapter.out.storage;

import java.net.URI;
import java.time.Duration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import vn.oks.media.MediaProperties.Storage;
import vn.oks.media.application.UnavailableService;
import vn.oks.media.application.port.out.PictureStore;
import vn.oks.media.domain.ContentHash;

/**
 * Two buckets, which have to be there: only the one with the published files is public.
 *
 * @see <a href="https://developers.cloudflare.com/r2/examples/aws/aws-sdk-java/">what R2 needs of this client</a>
 */
public final class S3PictureStore implements PictureStore, AutoCloseable {

    /** The hash of the content is in the address, so what is there never changes. */
    private static final String FOR_A_YEAR = "public, max-age=31536000, immutable";

    private final S3Client s3;
    private final String originals;
    private final String pictures;

    /**
     * Connects to nothing yet.
     *
     * @param timeout for storing one file, with every attempt it takes
     */
    public S3PictureStore(Storage settings, Duration connectTimeout, Duration timeout) {
        this.originals = settings.originalsBucket();
        this.pictures = settings.picturesBucket();
        this.s3 = S3Client.builder()
                .endpointOverride(URI.create(settings.endpoint()))
                .region(Region.of(settings.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(settings.accessKey(), settings.secretKey())))
                // R2 answers 403 to a body that is signed in chunks, and refuses the checksums the SDK adds by default.
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(true)
                        .chunkedEncodingEnabled(false)
                        .build())
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(connectTimeout)
                        .socketTimeout(timeout))
                .overrideConfiguration(configuration -> configuration.apiCallTimeout(timeout))
                .build();
    }

    @Override
    public boolean configured() {
        return true;
    }

    @Override
    public void storeOriginal(ContentHash hash, byte[] content, String mediaType) {
        store(
                PutObjectRequest.builder()
                        .bucket(originals)
                        .key(hash.value())
                        .contentType(mediaType)
                        .build(),
                content);
    }

    @Override
    public void publish(String path, byte[] content, String mediaType) {
        store(
                PutObjectRequest.builder()
                        .bucket(pictures)
                        .key(path)
                        .contentType(mediaType)
                        .cacheControl(FOR_A_YEAR)
                        .build(),
                content);
    }

    /** Any refusal counts as unavailable: it is about the keys or the bucket, so the next file would be refused as well. */
    private void store(PutObjectRequest request, byte[] content) {
        try {
            s3.putObject(request, RequestBody.fromBytes(content));
        } catch (AwsServiceException e) {
            // Neither the exception nor its message is passed on: the answer it quotes may name the key.
            throw new UnavailableService("Object storage: status " + e.statusCode());
        } catch (SdkException e) {
            throw new UnavailableService(
                    "Object storage: no answer (" + e.getClass().getSimpleName() + ")");
        }
    }

    @Override
    public void close() {
        s3.close();
    }
}
