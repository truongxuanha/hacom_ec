package vn.oks.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import vn.oks.TestcontainersConfiguration;

/** The limits as requests see them. Tests switch the limiter off by default; see config/application.yml. */
@SpringBootTest(
        properties = {
            "oks.platform.rate-limit.enabled=true",
            "oks.platform.rate-limit.internal-key=" + RateLimitTests.INTERNAL_KEY,
            "oks.platform.rate-limit.public-submit.capacity=2",
            "oks.platform.rate-limit.public-submit.period=1m"
        })
@AutoConfigureMockMvc
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
class RateLimitTests {

    static final String INTERNAL_KEY = "kX7v2-storefront-key-of-the-tests-Qp9";

    private static final String PUBLIC = "/api/v1/_fixtures/public-versioned";
    private static final String SUBMIT = "/api/v1/_fixtures/public-submit";
    private static final String ADMIN = "/api/v1/admin/_fixtures/versioned/1";
    private static final String CLIENT = "198.51.100.1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private StringRedisTemplate valkey;

    /** Every test starts with full buckets, whatever ran before it in this JVM. */
    @BeforeEach
    void emptyBuckets() {
        valkey.delete(bucketKeys());
    }

    @Test
    void allowedRequestsCarryRateLimitHeaders() throws Exception {
        submit(CLIENT)
                .andExpect(status().isNoContent())
                .andExpect(header().string("RateLimit-Policy", "2;w=60"))
                // Half a minute until the one token used is back.
                .andExpect(header().string("RateLimit", "limit=2, remaining=1, reset=30"));
    }

    @Test
    void exceedingLimitReturns429WithRetryAfter() throws Exception {
        submit(CLIENT).andExpect(status().isNoContent());
        submit(CLIENT).andExpect(status().isNoContent());

        String retryAfter = submit(CLIENT)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("platform.rate-limited"))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("RateLimit-Policy", "2;w=60"))
                .andExpect(header().string("RateLimit", startsWith("limit=2, remaining=0, reset=")))
                .andReturn()
                .getResponse()
                .getHeader(HttpHeaders.RETRY_AFTER);

        assertThat(retryAfter).isNotNull();
        // At most the time one token takes; rounded up, so never zero.
        assertThat(Long.parseLong(retryAfter)).isBetween(1L, 30L);
    }

    @Test
    void bucketsAreKeyedByClientIp() throws Exception {
        submit(CLIENT).andExpect(status().isNoContent());
        submit(CLIENT).andExpect(status().isNoContent());
        submit(CLIENT).andExpect(status().isTooManyRequests());

        submit("198.51.100.2").andExpect(status().isNoContent());

        assertThat(bucketKeys())
                .containsExactlyInAnyOrder("oks:rl:public-submit:198.51.100.1", "oks:rl:public-submit:198.51.100.2");
    }

    /** A /64 is one subscriber: moving to another address inside it must not bring a fresh bucket. */
    @Test
    void ipv6ClientsAreKeyedBySlash64() throws Exception {
        submit("2001:db8:1:2::1").andExpect(status().isNoContent());
        submit("2001:db8:1:2::2").andExpect(status().isNoContent());
        submit("2001:db8:1:2:ffff::3").andExpect(status().isTooManyRequests());

        submit("2001:db8:1:3::1").andExpect(status().isNoContent());

        assertThat(bucketKeys())
                .containsExactlyInAnyOrder(
                        "oks:rl:public-submit:2001:db8:1:2:0:0:0:0/64", "oks:rl:public-submit:2001:db8:1:3:0:0:0:0/64");
    }

    @Test
    void rejectionsAreCounted() throws Exception {
        double before = rejected();

        submit(CLIENT).andExpect(status().isNoContent());
        submit(CLIENT).andExpect(status().isNoContent());
        submit(CLIENT).andExpect(status().isTooManyRequests());

        assertThat(rejected() - before).isEqualTo(1);
    }

    /** Valkey must not keep a bucket for every address that ever called. */
    @Test
    void bucketsExpire() throws Exception {
        submit(CLIENT).andExpect(status().isNoContent());

        // The half minute until the bucket is full again, plus 15 minutes.
        assertThat(valkey.getExpire("oks:rl:public-submit:" + CLIENT)).isBetween(900L, 930L);
    }

    /** All it does is to keep a public read from being counted: whoever finds it out is not signed in with it. */
    @Test
    void theInternalKeyOpensNoAdminPath() throws Exception {
        mvc.perform(get(PUBLIC).header("X-OKS-Internal-Key", INTERNAL_KEY))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("RateLimit"));

        mvc.perform(get(ADMIN).header("X-OKS-Internal-Key", INTERNAL_KEY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("platform.unauthenticated"));
    }

    /** The limiter runs inside the security chain: it sees who is logged in, and refused requests never reach it. */
    @Test
    void adminBucketsAreKeyedByUser() throws Exception {
        mvc.perform(get(ADMIN).with(user("alice")))
                .andExpect(status().isOk())
                .andExpect(header().string("RateLimit-Policy", "600;w=60"));
        mvc.perform(get(ADMIN).with(user("bob"))).andExpect(status().isOk());
        mvc.perform(get(ADMIN)).andExpect(status().isUnauthorized());

        assertThat(bucketKeys()).containsExactlyInAnyOrder("oks:rl:admin:alice", "oks:rl:admin:bob");
    }

    private ResultActions submit(String remoteAddress) throws Exception {
        return mvc.perform(post(SUBMIT).with(request -> {
            request.setRemoteAddr(remoteAddress);
            return request;
        }));
    }

    private Set<String> bucketKeys() {
        return valkey.keys("oks:rl:*");
    }

    private double rejected() {
        Counter counter = meters.find("oks.ratelimit.rejected")
                .tag("group", "public-submit")
                .counter();
        return counter == null ? 0 : counter.count();
    }
}
