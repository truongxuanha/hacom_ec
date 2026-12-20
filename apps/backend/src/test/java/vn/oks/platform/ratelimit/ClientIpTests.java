package vn.oks.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestClient;
import vn.oks.TestcontainersConfiguration;

/**
 * What a proxy says about the client ({@code X-Forwarded-For}, {@code X-Forwarded-Proto}) counts only when a trusted
 * proxy says it. A real server, because Tomcat is what reads those headers. The test client connects from 127.0.0.1.
 */
class ClientIpTests {

    private static final String SUBMIT = "/api/v1/_fixtures/public-submit";
    private static final String CSRF = "/api/v1/auth/csrf";

    /** By default Tomcat trusts loopback and private network addresses, so the test client is a trusted proxy. */
    @Nested
    @SpringBootTest(
            webEnvironment = RANDOM_PORT,
            properties = {
                "oks.platform.rate-limit.enabled=true",
                "oks.platform.rate-limit.public-submit.capacity=1",
                "oks.platform.rate-limit.public-submit.period=1m"
            })
    @ActiveProfiles({"api", "fixtures"})
    @Import(TestcontainersConfiguration.class)
    class FromATrustedProxy {

        @LocalServerPort
        private int port;

        @Autowired
        private StringRedisTemplate valkey;

        @BeforeEach
        void emptyBuckets() {
            valkey.delete(valkey.keys("oks:rl:*"));
        }

        @Test
        void forwardedForFromTrustedProxyIsUsed() {
            assertThat(submit(port, "203.0.113.7")).isEqualTo(204);
            assertThat(submit(port, "203.0.113.7")).isEqualTo(429);

            assertThat(submit(port, "203.0.113.8")).isEqualTo(204);
        }

        /** The proxy appends the address it saw; whatever the client sent sits to the left and counts for nothing. */
        @Test
        void entriesTheClientPutInFrontOfTheProxysAreIgnored() {
            assertThat(submit(port, "192.0.2.1, 203.0.113.7")).isEqualTo(204);

            assertThat(submit(port, "192.0.2.2, 203.0.113.7")).isEqualTo(429);
        }

        @Test
        void csrfCookieIsSecureBehindATlsProxy() {
            assertThat(csrfCookie(port, "https")).startsWith("XSRF-TOKEN=").contains("Secure");
        }
    }

    @Nested
    @SpringBootTest(
            webEnvironment = RANDOM_PORT,
            properties = {
                "oks.platform.rate-limit.enabled=true",
                "oks.platform.rate-limit.public-submit.capacity=1",
                "oks.platform.rate-limit.public-submit.period=1m"
            })
    // No peer of this test is trusted.
    @TestPropertySource(properties = "server.tomcat.remoteip.internal-proxies=10\\\\.255\\\\.255\\\\.255")
    @ActiveProfiles({"api", "fixtures"})
    @Import(TestcontainersConfiguration.class)
    class FromAnUntrustedPeer {

        @LocalServerPort
        private int port;

        @Autowired
        private StringRedisTemplate valkey;

        @BeforeEach
        void emptyBuckets() {
            valkey.delete(valkey.keys("oks:rl:*"));
        }

        @Test
        void spoofedForwardedForFromUntrustedPeerIsIgnored() {
            assertThat(submit(port, "203.0.113.7")).isEqualTo(204);
            assertThat(submit(port, "203.0.113.8")).isEqualTo(429);

            assertThat(valkey.keys("oks:rl:*")).containsExactly("oks:rl:public-submit:127.0.0.1");
        }

        @Test
        void spoofedForwardedProtoDoesNotMakeTheRequestSecure() {
            assertThat(csrfCookie(port, "https")).startsWith("XSRF-TOKEN=").doesNotContain("Secure");
        }
    }

    private static int submit(int port, String forwardedFor) {
        return client(port)
                .post()
                .uri(SUBMIT)
                .header("X-Forwarded-For", forwardedFor)
                .exchange((request, response) -> response.getStatusCode().value());
    }

    /** The endpoint need not exist: the security chain sets the cookie before anything looks for one. */
    private static String csrfCookie(int port, String forwardedProto) {
        ResponseEntity<Void> response = client(port)
                .get()
                .uri(CSRF)
                .header("X-Forwarded-Proto", forwardedProto)
                .exchange((request, received) -> ResponseEntity.status(received.getStatusCode())
                        .headers(received.getHeaders())
                        .build());
        return String.join("\n", response.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE));
    }

    private static RestClient client(int port) {
        return RestClient.create("http://localhost:" + port);
    }
}
