package vn.oks.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestClient;
import vn.oks.TestcontainersConfiguration;

/**
 * Who a request is counted under. What a proxy says about the client ({@code X-Forwarded-For},
 * {@code X-Forwarded-Proto}) counts only when a trusted proxy says it: a real server is used for that, because Tomcat is
 * what reads those headers, and the test client connects from 127.0.0.1. Grouping of addresses needs no server.
 */
class ClientIpTests {

    private static final String SUBMIT = "/api/v1/_fixtures/public-submit";
    private static final String CSRF = "/api/v1/auth/csrf";

    /** One IPv6 subscriber holds a whole /64 and picks addresses in it at will. */
    @Nested
    class AddressGrouping {

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "2001:db8:1:2::1",
                    "2001:db8:1:2:ffff:ffff:ffff:ffff",
                    "2001:0DB8:0001:0002:0000:0000:0000:0001"
                })
        void ipv6AddressesOfOneSlash64AreOneClient(String address) {
            assertThat(countedAs(address)).isEqualTo("2001:db8:1:2:0:0:0:0/64");
        }

        @Test
        void anotherSlash64IsAnotherClient() {
            assertThat(countedAs("2001:db8:1:3::1")).isNotEqualTo(countedAs("2001:db8:1:2::1"));
        }

        /** The zone names an interface of this machine, not the client's network. */
        @Test
        void zoneOfALinkLocalAddressIsLeftOut() {
            assertThat(countedAs("fe80::1%eth0")).isEqualTo("fe80:0:0:0:0:0:0:0/64");
        }

        @Test
        void ipv4AddressIsKeptWhole() {
            assertThat(countedAs("203.0.113.7")).isEqualTo("203.0.113.7");
        }

        /** Otherwise all of IPv4, written this way, would fall into one /64. */
        @ParameterizedTest
        @ValueSource(strings = {"::ffff:203.0.113.7", "0:0:0:0:0:ffff:cb00:7107"})
        void ipv4MappedAddressIsTheIpv4Address(String address) {
            assertThat(countedAs(address)).isEqualTo("203.0.113.7");
        }

        @ParameterizedTest
        @ValueSource(strings = {"unknown", "client.example:443", "2001:db8::zz", "[2001:db8::1]:443"})
        void whatIsNotAnAddressIsUsedAsIs(String address) {
            assertThat(countedAs(address)).isEqualTo(address);
        }

        private String countedAs(String remoteAddress) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRemoteAddr(remoteAddress);
            return ClientIp.of(request);
        }
    }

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
