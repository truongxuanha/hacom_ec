package vn.oks.delivery.adapter.out.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.delivery.DeliveryProperties;
import vn.oks.delivery.application.port.out.EdgeCache;
import vn.oks.delivery.application.port.out.Storefronts;

/** Which settings a worker starts with, through the variables and the application.yml that ship. */
@ExtendWith(OutputCaptureExtension.class)
class DeliveryHttpConfigurationTests {

    private static final String KEY = "revalidate-key-of-the-tests-0123456789";
    private static final String ORIGINS = "OKS_STOREFRONT_ORIGINS=http://storefront-1:3000, http://storefront-2:3000";
    private static final String ZONE = "CLOUDFLARE_ZONE_ID=0123456789abcdef0123456789abcdef";
    private static final String TOKEN = "CLOUDFLARE_API_TOKEN=cloudflare-token-of-the-tests";
    private static final String BASE_URL = "OKS_PUBLIC_BASE_URL=https://oks.example";

    private final ApplicationContextRunner application = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withInitializer(
                    context -> context.getEnvironment().setConversionService(new ApplicationConversionService()))
            .withPropertyValues("spring.config.location=classpath:/")
            .withBean(JsonMapper.class, () -> JsonMapper.builder().build())
            .withUserConfiguration(DeliveryHttpConfiguration.class);
    private final ApplicationContextRunner local = application.withPropertyValues("spring.profiles.active=worker");
    private final ApplicationContextRunner prod = application.withPropertyValues("spring.profiles.active=prod,worker");

    @Test
    void prodStartsWithAStorefrontAndItsKeyAndWithoutCloudflare() {
        prod.withPropertyValues(ORIGINS, "OKS_REVALIDATE_KEY=" + KEY).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(Storefronts.class).configured()).isTrue();
            assertThat(context.getBean(EdgeCache.class)).isInstanceOf(NoEdgeCache.class);
        });
    }

    @Test
    void cloudflareIsUsedWhenItIsConfigured() {
        prod.withPropertyValues(ORIGINS, "OKS_REVALIDATE_KEY=" + KEY, ZONE, TOKEN, BASE_URL)
                .run(context -> assertThat(context.getBean(EdgeCache.class)).isInstanceOf(CloudflareEdgeCache.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0s", "-1s"})
    void aWarmUpWithoutTimeStopsTheStart(String limit) {
        prod.withPropertyValues(ORIGINS, "OKS_REVALIDATE_KEY=" + KEY, "oks.delivery.warm-up-limit=" + limit)
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .hasStackTraceContaining("oks.delivery.warm-up-limit must be positive"));
    }

    @Test
    void theWarmUpHasThirtySecondsUnlessToldOtherwise() {
        local.run(
                context -> assertThat(context.getBean(DeliveryProperties.class).warmUpLimit())
                        .hasSeconds(30));
    }

    @Test
    void outsideProdNothingIsNeeded() {
        local.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(Storefronts.class).configured()).isFalse();
            assertThat(context.getBean(EdgeCache.class)).isInstanceOf(NoEdgeCache.class);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", ",", " , "})
    void prodDoesNotStartWithoutAStorefront(String origins) {
        prod.withPropertyValues("OKS_STOREFRONT_ORIGINS=" + origins, "OKS_REVALIDATE_KEY=" + KEY)
                .run(context ->
                        assertThat(startupFailure(context)).contains("(OKS_STOREFRONT_ORIGINS) must be set in prod"));
    }

    @Test
    void prodDoesNotStartWithoutTheKey() {
        prod.withPropertyValues(ORIGINS)
                .run(context -> assertThat(startupFailure(context)).contains("oks.delivery.revalidate-key"));
    }

    /** Every job would fail, days after the mistake. */
    @Test
    void aStorefrontWithoutTheKeyIsAMistakeAnywhere() {
        local.withPropertyValues(ORIGINS)
                .run(context -> assertThat(startupFailure(context)).contains("oks.delivery.revalidate-key"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "short-secret",
                "31-characters-are-one-too-few-x",
                "a key with spaces is not one a header keeps",
                "khóa-tiếng-việt-không-gửi-được-qua-header"
            })
    void anUnusableKeyStopsTheWorkerWithoutBeingShown(String key, CapturedOutput output) {
        local.withPropertyValues(ORIGINS, "OKS_REVALIDATE_KEY=" + key)
                .run(context -> assertThat(startupFailure(context))
                        .contains("oks.delivery.revalidate-key")
                        .doesNotContain(key));
        assertThat(output).doesNotContain(key);
    }

    @Test
    void oneWrongAddressAmongSeveralStopsTheWorkerWithoutBeingShown(CapturedOutput output) {
        local.withPropertyValues(
                        "OKS_STOREFRONT_ORIGINS=http://storefront-1:3000,http://user:pass-word@storefront-2",
                        "OKS_REVALIDATE_KEY=" + KEY)
                .run(context -> assertThat(startupFailure(context))
                        .contains("oks.delivery.storefront-origins")
                        .doesNotContain("pass-word"));
        assertThat(output).doesNotContain("pass-word");
    }

    @ParameterizedTest
    @CsvSource({
        "CLOUDFLARE_ZONE_ID=0123456789abcdef0123456789abcdef, oks.delivery.cloudflare.api-token",
        "CLOUDFLARE_API_TOKEN=cloudflare-token-of-the-tests, oks.delivery.cloudflare.zone-id"
    })
    void halfOfCloudflareStopsTheWorker(String half, String missing) {
        local.withPropertyValues(half, BASE_URL)
                .run(context -> assertThat(startupFailure(context)).contains(missing));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "OKS_PUBLIC_BASE_URL=https://oks.example/shop"})
    void cloudflareNeedsTheAddressOfTheSite(String setting) {
        ApplicationContextRunner configured = local.withPropertyValues(ZONE, TOKEN);
        (setting.isEmpty() ? configured : configured.withPropertyValues(setting))
                .run(context -> assertThat(startupFailure(context)).contains("oks.delivery.public-base-url"));
    }

    @ParameterizedTest
    @CsvSource({
        "CLOUDFLARE_ZONE_ID=../../accounts, CLOUDFLARE_API_TOKEN=valid-token, oks.delivery.cloudflare.zone-id",
        "CLOUDFLARE_ZONE_ID=0123456789abcdef0123456789abcdef, CLOUDFLARE_API_TOKEN=bro ken, oks.delivery.cloudflare.api-token"
    })
    void whatCannotBeAZoneOrATokenStopsTheWorkerWithoutBeingShown(String zone, String token, String property) {
        local.withPropertyValues(zone, token, BASE_URL)
                .run(context -> assertThat(startupFailure(context))
                        .contains(property)
                        .doesNotContain("accounts")
                        .doesNotContain("bro ken"));
    }

    /** The api stores the jobs and knows nothing else about them, so a mistake in these settings does not concern it. */
    @Test
    void theApiReadsNoneOfThis() {
        application
                .withPropertyValues("spring.profiles.active=prod,api", "OKS_REVALIDATE_KEY=short", TOKEN)
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .doesNotHaveBean(DeliveryProperties.class)
                        .doesNotHaveBean(Storefronts.class));
    }

    @Test
    void theSettingsKeepTheirSecretsWhenPrinted() {
        prod.withPropertyValues(ORIGINS, "OKS_REVALIDATE_KEY=" + KEY, ZONE, TOKEN, BASE_URL)
                .run(context -> assertThat(
                                context.getBean(DeliveryProperties.class).toString())
                        .contains("revalidateKey=hidden", "apiToken=hidden")
                        .doesNotContain(KEY)
                        .doesNotContain("cloudflare-token"));
    }

    /** As it is logged, with every cause. */
    private static String startupFailure(AssertableApplicationContext context) {
        assertThat(context).hasFailed();
        StringWriter report = new StringWriter();
        Objects.requireNonNull(context.getStartupFailure()).printStackTrace(new PrintWriter(report));
        return report.toString();
    }
}
