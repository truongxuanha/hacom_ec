package vn.oks.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class IdentityPropertiesTests {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(IdentityConfiguration.class);

    /** With the real application.yml, the way the application reads it. */
    private final ApplicationContextRunner withApplicationYml =
            runner.withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    void loginDefaultsAreFiveFromOnePlaceAndTwentyForOneAddressInFifteenMinutes() {
        withApplicationYml.run(context -> {
            IdentityProperties.Login login =
                    context.getBean(IdentityProperties.class).login();
            assertThat(login.pairThreshold()).isEqualTo(5);
            assertThat(login.emailThreshold()).isEqualTo(20);
            assertThat(login.window()).isEqualTo(Duration.ofMinutes(15));
        });
    }

    @Test
    void theCodeHasTheSameDefaultsWithoutAnyFile() {
        runner.run(context -> {
            IdentityProperties.Login login =
                    context.getBean(IdentityProperties.class).login();
            assertThat(login).isEqualTo(new IdentityProperties.Login(5, 20, Duration.ofMinutes(15)));
        });
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "oks.identity.login.pair-threshold=0",
                "oks.identity.login.email-threshold=0",
                "oks.identity.login.window=0s",
                "oks.identity.login.window=59s"
            })
    void refusesCountersThatCouldNeverWorkOrNeverEnd(String setting) {
        runner.withPropertyValues(setting).run(context -> assertThat(context).hasFailed());
    }

    @Test
    void bootstrapSettingsComeFromTheEnvironmentVariablesOfTheDeployment() {
        withApplicationYml
                .withPropertyValues(
                        "OKS_BOOTSTRAP_ADMIN_EMAIL=boss@oks.vn",
                        "OKS_BOOTSTRAP_ADMIN_PASSWORD=a long passphrase here",
                        "OKS_BOOTSTRAP_ADMIN_NAME=The Boss")
                .run(context -> {
                    IdentityProperties.Bootstrap bootstrap =
                            context.getBean(IdentityProperties.class).bootstrap();
                    assertThat(bootstrap.email()).isEqualTo("boss@oks.vn");
                    assertThat(bootstrap.password()).isEqualTo("a long passphrase here");
                    assertThat(bootstrap.name()).isEqualTo("The Boss");
                });
    }

    @Test
    void withoutThemThereIsNothingToBootstrapAndTheNameIsAdministrator() {
        withApplicationYml.run(context -> {
            IdentityProperties.Bootstrap bootstrap =
                    context.getBean(IdentityProperties.class).bootstrap();
            assertThat(bootstrap.email()).isNull();
            assertThat(bootstrap.password()).isNull();
            assertThat(bootstrap.name()).isEqualTo("Administrator");
        });
    }

    /** Deployment tools pass a variable that is not set as an empty one. */
    @Test
    void emptyVariablesCountAsNotSet() {
        withApplicationYml
                .withPropertyValues(
                        "OKS_BOOTSTRAP_ADMIN_EMAIL=", "OKS_BOOTSTRAP_ADMIN_PASSWORD=  ", "OKS_BOOTSTRAP_ADMIN_NAME= ")
                .run(context -> {
                    IdentityProperties.Bootstrap bootstrap =
                            context.getBean(IdentityProperties.class).bootstrap();
                    assertThat(bootstrap.email()).isNull();
                    assertThat(bootstrap.password()).isNull();
                    assertThat(bootstrap.name()).isEqualTo("Administrator");
                });
    }

    @Test
    void thePasswordIsNotInWhatGetsPrinted() {
        runner.withPropertyValues(
                        "oks.identity.bootstrap.email=boss@oks.vn",
                        "oks.identity.bootstrap.password=a long passphrase here")
                .run(context -> {
                    IdentityProperties properties = context.getBean(IdentityProperties.class);
                    assertThat(properties.toString()).doesNotContain("passphrase");
                    assertThat(properties.bootstrap().toString()).contains("boss@oks.vn");
                });
    }

    /** An env file hands its quotes over as part of the value. */
    @Test
    void quotesAroundTheAddressAndTheNameOfAnEnvFileAreNotPartOfThem() {
        runner.withPropertyValues(
                        "oks.identity.bootstrap.email=\"owner@oks.vn\"",
                        "oks.identity.bootstrap.name='Site Owner'",
                        "oks.identity.bootstrap.password=\"quotes that belong to the password\"")
                .run(context -> {
                    IdentityProperties.Bootstrap bootstrap =
                            context.getBean(IdentityProperties.class).bootstrap();
                    assertThat(bootstrap.email()).isEqualTo("owner@oks.vn");
                    assertThat(bootstrap.name()).isEqualTo("Site Owner");
                    // A password may start and end with a quote: it is never touched.
                    assertThat(bootstrap.password()).isEqualTo("\"quotes that belong to the password\"");
                });
    }

    @Test
    void aQuoteThatIsNotOneOfAPairStays() {
        runner.withPropertyValues(
                        "oks.identity.bootstrap.email=\"owner@oks.vn",
                        "oks.identity.bootstrap.name=Site 'Owner'",
                        "oks.identity.bootstrap.password=x")
                .run(context -> {
                    IdentityProperties.Bootstrap bootstrap =
                            context.getBean(IdentityProperties.class).bootstrap();
                    assertThat(bootstrap.email()).isEqualTo("\"owner@oks.vn");
                    assertThat(bootstrap.name()).isEqualTo("Site 'Owner'");
                });
    }

    @Test
    void anAddressOfQuotesAloneIsNoAddress() {
        runner.withPropertyValues(
                        "oks.identity.bootstrap.email=\"\"",
                        "oks.identity.bootstrap.name=''",
                        "oks.identity.bootstrap.password=x")
                .run(context -> {
                    IdentityProperties.Bootstrap bootstrap =
                            context.getBean(IdentityProperties.class).bootstrap();
                    assertThat(bootstrap.email()).isNull();
                    assertThat(bootstrap.name()).isEqualTo("Administrator");
                });
    }
}
