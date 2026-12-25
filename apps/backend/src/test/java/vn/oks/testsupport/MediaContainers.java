package vn.oks.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;
import vn.oks.media.MediaProperties.Imgproxy;
import vn.oks.media.MediaProperties.Storage;

/**
 * The object storage and imgproxy, set as in the dev compose file, for the few tests that need them: they start when this
 * class is first used, and are not part of {@link TestContainers}.
 */
public final class MediaContainers {

    public static final String ORIGINALS = "oks-originals";
    public static final String PICTURES = "oks-pictures";

    private static final String ACCESS_KEY = "oks-worker";
    private static final String SECRET_KEY = "oks-worker-secret";
    private static final String IMGPROXY_SECRET = "imgproxy-secret-of-the-tests-0123456789";
    private static final int STORAGE_PORT = 8333;
    private static final int IMGPROXY_PORT = 8080;
    private static final Duration START = Duration.ofMinutes(1);

    private static final Network NETWORK = Network.newNetwork();

    /** With the keys and rights of the dev compose file. */
    private static final GenericContainer<?> OBJECT_STORAGE = new GenericContainer<>(
                    DockerImageName.parse("chrislusf/seaweedfs:4.59"))
            .withNetwork(NETWORK)
            .withNetworkAliases("object-storage")
            .withCopyFileToContainer(
                    MountableFile.forHostPath(TestContainers.repositoryFile("infra/object-storage/s3.json"), 0644),
                    "/etc/s3.json")
            .withCommand("server", "-s3", "-s3.config=/etc/s3.json", "-ip=localhost", "-ip.bind=0.0.0.0")
            .withExposedPorts(STORAGE_PORT)
            .waitingFor(Wait.forHttp("/healthz").forPort(STORAGE_PORT));

    private static final GenericContainer<?> IMGPROXY = newImgproxy("http://object-storage:" + STORAGE_PORT);

    static {
        OBJECT_STORAGE.start();
        makeBuckets();
        IMGPROXY.start();
    }

    private MediaContainers() {}

    public static Storage storage() {
        return new Storage(
                "http://" + OBJECT_STORAGE.getHost() + ":" + OBJECT_STORAGE.getMappedPort(STORAGE_PORT),
                "auto",
                ACCESS_KEY,
                SECRET_KEY,
                ORIGINALS,
                PICTURES);
    }

    public static Imgproxy imgproxy() {
        return settingsOf(IMGPROXY);
    }

    /** Of a container of {@link #newImgproxy}, once it is started. */
    public static Imgproxy settingsOf(GenericContainer<?> imgproxy) {
        return new Imgproxy(
                "http://" + imgproxy.getHost() + ":" + imgproxy.getMappedPort(IMGPROXY_PORT), IMGPROXY_SECRET);
    }

    /** One that is not started, and takes the originals from the given storage. */
    public static GenericContainer<?> newImgproxy(String storageEndpoint) {
        return new GenericContainer<>(DockerImageName.parse("darthsim/imgproxy:v4.0.28"))
                .withNetwork(NETWORK)
                .withEnv("IMGPROXY_USE_S3", "true")
                .withEnv("IMGPROXY_S3_ENDPOINT", storageEndpoint)
                .withEnv("IMGPROXY_S3_ENDPOINT_USE_PATH_STYLE", "true")
                .withEnv("IMGPROXY_S3_REGION", "auto")
                .withEnv("AWS_ACCESS_KEY_ID", "oks-imgproxy")
                .withEnv("AWS_SECRET_ACCESS_KEY", "oks-imgproxy-secret")
                .withEnv("IMGPROXY_ALLOWED_SOURCES", "s3://" + ORIGINALS + "/")
                .withEnv("IMGPROXY_MAX_SRC_RESOLUTION", "50")
                .withEnv("IMGPROXY_DOWNLOAD_TIMEOUT", "15")
                .withEnv("IMGPROXY_TIMEOUT", "18")
                .withEnv("IMGPROXY_ENABLE_DEBUG_HEADERS", "true")
                .withEnv("IMGPROXY_SECRET", IMGPROXY_SECRET)
                .withExposedPorts(IMGPROXY_PORT)
                .waitingFor(Wait.forHttp("/health").forPort(IMGPROXY_PORT));
    }

    /**
     * The application never does this. With the curl of the image, as in the dev compose file. In this thread: any other one,
     * such as that of Awaitility, would wait for the initialization of this class, which waits for it.
     */
    private static void makeBuckets() {
        long start = System.nanoTime();
        try {
            for (String bucket : List.of(ORIGINALS, PICTURES)) {
                while (!put("/" + bucket) || !put("/" + bucket + "/ready")) {
                    if (System.nanoTime() - start > START.toNanos()) {
                        throw new IllegalStateException("The object storage does not take the bucket " + bucket);
                    }
                    Thread.sleep(200);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** An empty body makes a bucket, or a file in it. The storage answers a little before it can keep a file. */
    private static boolean put(String path) throws IOException, InterruptedException {
        String status = OBJECT_STORAGE
                .execInContainer(
                        "curl",
                        "-s",
                        "-o",
                        "/dev/null",
                        "-w",
                        "%{http_code}",
                        "-X",
                        "PUT",
                        "--aws-sigv4",
                        "aws:amz:auto:s3",
                        "--user",
                        ACCESS_KEY + ":" + SECRET_KEY,
                        "http://localhost:" + STORAGE_PORT + path)
                .getStdout();
        // 409: the bucket is there already.
        return status.equals("200") || status.equals("409");
    }
}
