package vn.oks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.stereotype.Component;
import vn.oks.archfixture.ddd.domain.IdRefInvoice;
import vn.oks.archfixture.demo.adapter.in.web.GoodController;
import vn.oks.archfixture.demo.application.GoodUseCase;
import vn.oks.archfixture.demo.domain.CleanAggregate;
import vn.oks.archfixture.hex.adapter.in.web.BypassingController;
import vn.oks.archfixture.hex.application.command.PortOnlyCommand;
import vn.oks.archfixture.hex.application.port.out.MisplacedViewPort;
import vn.oks.archfixture.identity.adapter.out.persistence.OwnSchemaAccess;

/**
 * Proves that each rule in {@link ArchitectureRules} really fails on code that breaks it.
 * <p>
 * A rule that cannot fail is worse than no rule: the real {@code ArchitectureTests} pass today because they find nothing
 * to check. Every test here runs one rule against the violating classes in {@code vn.oks.archfixture} and asserts both
 * the {@link AssertionError} and that its message names the offending class (and not a compliant neighbour).
 */
class ArchitectureRulesSelfTests {

    /** Violating and compliant fixtures, plus generated jOOQ code so the fixtures' jOOQ references resolve. */
    private static final JavaClasses FIXTURES =
            new ClassFileImporter().importPackages("vn.oks.archfixture", "vn.oks.jooq");

    @Test
    void domainRuleRejectsSpringInDomain() {
        assertRuleFails(ArchitectureRules.DOMAIN_IS_FRAMEWORK_FREE, "BadDomainService", "CleanAggregate");
    }

    @Test
    void domainRuleRejectsDependencyOnAdapter() {
        assertRuleFails(ArchitectureRules.DOMAIN_DOES_NOT_DEPEND_ON_OUTER_LAYERS, "BadDomainLeak", "CleanAggregate");
    }

    @Test
    void domainRuleRejectsDependencyOnApplication() {
        assertRuleFails(
                ArchitectureRules.DOMAIN_DOES_NOT_DEPEND_ON_OUTER_LAYERS, "BadDomainUsesUseCase", "CleanAggregate");
    }

    @Test
    void applicationRuleRejectsAdapterDependency() {
        assertRuleFails(ArchitectureRules.APPLICATION_IS_ADAPTER_AND_FRAMEWORK_FREE, "BadUseCase", "GoodUseCase");
    }

    @Test
    void webAdapterRuleRejectsOutboundAdapterDependency() {
        assertRuleFails(ArchitectureRules.WEB_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS, "BadController", "GoodController");
    }

    @Test
    void jooqRuleRejectsForeignSchemaAccess() {
        assertRuleFails(
                ArchitectureRules.GENERATED_JOOQ_ONLY_IN_OWN_MODULE_OUTBOUND_ADAPTERS,
                "ForeignAccess",
                "OwnSchemaAccess");
    }

    @Test
    void fieldInjectionRuleRejectsAutowiredField() {
        assertRuleFails(ArchitectureRules.NO_FIELD_INJECTION, "FieldInjectedController", "GoodController");
    }

    @ParameterizedTest
    @ValueSource(strings = {"plain", "composite", "written", "writtenByComposite", "throughMetaAnnotation"})
    void cacheRuleRejectsFillingWithoutTheLoader(String method) {
        assertRuleFails(
                ArchitectureRules.CACHES_ARE_FILLED_THROUGH_THE_LOADER,
                "UnsynchronizedLookup." + method + "(",
                "SynchronizedLookup.");
    }

    @Test
    void nullMarkedRuleRejectsPackageWithoutNullMarked() {
        JavaClasses nullChecks = new ClassFileImporter().importPackages("vn.oks.archfixture.nullcheck");

        assertRuleFails(
                nullChecks,
                ArchitectureRules.PACKAGES_ARE_NULL_MARKED,
                "vn.oks.archfixture.nullcheck.unmarked",
                "vn.oks.archfixture.nullcheck.marked");
    }

    @Test
    void hexagonalRuleRejectsUseCaseUsingAdapterDirectly() {
        JavaClasses hexagon = new ClassFileImporter().importPackages("vn.oks.archfixture.hex");

        assertRuleFails(hexagon, ArchitectureRules.HEXAGONAL, "LeakyCommand", "PortOnlyCommand");
    }

    @Test
    void hexagonalRuleRejectsPrimaryAdapterUsingSecondaryPort() {
        JavaClasses hexagon = new ClassFileImporter().importPackages("vn.oks.archfixture.hex");

        assertRuleFails(hexagon, ArchitectureRules.HEXAGONAL, "BypassingController", "HexController");
    }

    @Test
    void hexagonalRuleRejectsSecondaryPortUsingPrimaryPortPackage() {
        JavaClasses hexagon = new ClassFileImporter().importPackages("vn.oks.archfixture.hex");

        assertRuleFails(hexagon, ArchitectureRules.HEXAGONAL, "MisplacedViewPort", "HexReadPort");
    }

    /**
     * {@code HEXAGONAL} is the only rule that knows these two layering mistakes; without this test the other rules could
     * be doing the work and the jMolecules rule might never be exercised.
     */
    @Test
    void onlyHexagonalRuleCatchesBypassingAdapterAndMisplacedType() {
        // The whole hex package, not just the two classes: jMolecules reads layers from package-info, which a
        // class-only
        // import leaves out. LeakyCommand is dropped because the application rule catches it too.
        JavaClasses violating = new ClassFileImporter()
                .withImportOption(location -> !location.contains("LeakyCommand"))
                .importPackages("vn.oks.archfixture.hex");

        assertThat(violating.contain(BypassingController.class)).isTrue();
        assertThat(violating.contain(MisplacedViewPort.class)).isTrue();

        for (ArchRule rule : new ArchRule[] {
            ArchitectureRules.DOMAIN_IS_FRAMEWORK_FREE,
            ArchitectureRules.DOMAIN_DOES_NOT_DEPEND_ON_OUTER_LAYERS,
            ArchitectureRules.APPLICATION_IS_ADAPTER_AND_FRAMEWORK_FREE,
            ArchitectureRules.WEB_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS,
            ArchitectureRules.GENERATED_JOOQ_ONLY_IN_OWN_MODULE_OUTBOUND_ADAPTERS,
            ArchitectureRules.NO_FIELD_INJECTION
        }) {
            assertThatCode(() -> rule.check(violating))
                    .as(rule.getDescription())
                    .doesNotThrowAnyException();
        }
        assertThatThrownBy(() -> ArchitectureRules.HEXAGONAL.check(violating)).isInstanceOf(AssertionError.class);
    }

    @Test
    void hexagonalRuleAcceptsConventionalLayout() {
        JavaClasses hexagon = new ClassFileImporter()
                .withImportOption(location -> !location.contains("LeakyCommand")
                        && !location.contains("BypassingController")
                        && !location.contains("Misplaced"))
                .importPackages("vn.oks.archfixture.hex");

        assertThat(hexagon.contain(PortOnlyCommand.class)).isTrue();
        assertThatCode(() -> ArchitectureRules.HEXAGONAL.check(hexagon)).doesNotThrowAnyException();
    }

    /**
     * jMolecules reads its layers from {@code package-info} annotations; a package without one silently falls into the
     * "unannotated" layer, which is not constrained at all. This rule is what makes a missing annotation a build error.
     */
    @Test
    void layerAnnotationRuleRejectsUnannotatedLayerPackages() {
        assertThatThrownBy(() -> ArchitectureRules.HEXAGONAL_LAYER_PACKAGES_ARE_ANNOTATED.check(FIXTURES))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("vn.oks.archfixture.demo.adapter.in.web")
                .hasMessageContaining("@PrimaryAdapter")
                .hasMessageContaining("vn.oks.archfixture.demo.adapter.out.persistence")
                .hasMessageContaining("@SecondaryAdapter")
                .hasMessageContaining("vn.oks.archfixture.demo.application.command")
                .hasMessageContaining("vn.oks.archfixture.demo.application.query")
                .hasMessageContaining("@PrimaryPort")
                .hasMessageContaining("vn.oks.archfixture.demo.application.port.out")
                .hasMessageContaining("@SecondaryPort")
                .message()
                .doesNotContain("vn.oks.archfixture.hex");
    }

    @Test
    void layerAnnotationRuleAcceptsAnnotatedLayerPackages() {
        JavaClasses hexagon = new ClassFileImporter().importPackages("vn.oks.archfixture.hex");

        assertThat(hexagon).isNotEmpty();
        assertThatCode(() -> ArchitectureRules.HEXAGONAL_LAYER_PACKAGES_ARE_ANNOTATED.check(hexagon))
                .doesNotThrowAnyException();
    }

    @Test
    void dddRuleRejectsAggregateHoldingAnotherAggregate() {
        JavaClasses domain = new ClassFileImporter().importPackages("vn.oks.archfixture.ddd");

        assertRuleFails(domain, ArchitectureRules.DDD, "LeakyOrder", "IdRefInvoice");
    }

    @Test
    void dddRuleAcceptsAggregateReferringByIdentifier() {
        JavaClasses invoice = new ClassFileImporter().importClasses(IdRefInvoice.class);

        assertThatCode(() -> ArchitectureRules.DDD.check(invoice)).doesNotThrowAnyException();
    }

    @Test
    void compliantFixturesPassEveryRule() {
        JavaClasses compliant = new ClassFileImporter()
                .importClasses(CleanAggregate.class, GoodUseCase.class, GoodController.class, OwnSchemaAccess.class);

        for (ArchRule rule : new ArchRule[] {
            ArchitectureRules.DOMAIN_IS_FRAMEWORK_FREE,
            ArchitectureRules.DOMAIN_DOES_NOT_DEPEND_ON_OUTER_LAYERS,
            ArchitectureRules.APPLICATION_IS_ADAPTER_AND_FRAMEWORK_FREE,
            ArchitectureRules.WEB_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS,
            ArchitectureRules.GENERATED_JOOQ_ONLY_IN_OWN_MODULE_OUTBOUND_ADAPTERS,
            ArchitectureRules.NO_FIELD_INJECTION
        }) {
            assertThatCode(() -> rule.check(compliant))
                    .as(rule.getDescription())
                    .doesNotThrowAnyException();
        }
    }

    @Test
    void nullMarkedRuleAcceptsPackageWithNullMarked() {
        JavaClasses marked = new ClassFileImporter().importPackages("vn.oks.archfixture.nullcheck.marked");

        assertThat(marked).isNotEmpty();
        assertThatCode(() -> ArchitectureRules.PACKAGES_ARE_NULL_MARKED.check(marked))
                .doesNotThrowAnyException();
    }

    /**
     * {@code @SpringBootApplication} scans {@code vn.oks} and test classes are on the test classpath, so a fixture with a
     * stereotype would become a bean in every {@code @SpringBootTest}. Fixtures carry their framework dependency without
     * one (for example by calling a Spring utility).
     */
    @Test
    void fixturesAreNotSpringComponents() {
        ArchRuleDefinition.noClasses()
                .that()
                .resideInAPackage("vn.oks.archfixture..")
                .should()
                .beAnnotatedWith(Component.class)
                .orShould()
                .beMetaAnnotatedWith(Component.class)
                .check(FIXTURES);
    }

    /**
     * The jOOQ rule's origin test, as a table. The self-test above covers the fixture layout
     * ({@code vn.oks.archfixture.<module>.adapter.out}); this covers the real layout and the platform exception, which no
     * fixture can reach because platform code lives under {@code vn.oks.platform}.
     */
    @ParameterizedTest(name = "{0} may use schema {1}: {2}")
    @CsvSource({
        "vn.oks.identity.adapter.out.persistence, identity, true",
        "vn.oks.identity.adapter.out.query, identity, true",
        "vn.oks.identity.adapter.out, identity, true",
        "vn.oks.archfixture.identity.adapter.out.persistence, identity, true",
        "vn.oks.platform.persistence, platform, true",
        "vn.oks.platform.adapter.out.persistence, platform, true",
        "vn.oks.platform.persistence, identity, false",
        "vn.oks.catalog.adapter.out.persistence, identity, false",
        "vn.oks.archfixture.other.adapter.out.persistence, identity, false",
        "vn.oks.identity.adapter.in.web, identity, false",
        "vn.oks.identity.application.command, identity, false",
        "vn.oks.identity.domain, identity, false",
        "vn.oks.identity, identity, false",
        "vn.oks.identity.adapter.out.persistence, platform, false",
        "vn.oks.identity.adapter.outbound, identity, false",
        "vn.oks.identity.adapter.out.persistence, '', false",
        "vn.oks.platform.persistence, '', false",
    })
    void generatedJooqAccessDependsOnOriginPackageAndSchema(String originPackage, String schema, boolean allowed) {
        assertThat(ArchitectureRules.mayUseGeneratedJooq(originPackage, schema)).isEqualTo(allowed);
    }

    private static void assertRuleFails(ArchRule rule, String offender, String compliantNeighbour) {
        assertRuleFails(FIXTURES, rule, offender, compliantNeighbour);
    }

    private static void assertRuleFails(
            JavaClasses classes, ArchRule rule, String offender, String compliantNeighbour) {
        assertThatThrownBy(() -> rule.check(classes))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining(offender)
                .message()
                .doesNotContain(compliantNeighbour);
    }
}
