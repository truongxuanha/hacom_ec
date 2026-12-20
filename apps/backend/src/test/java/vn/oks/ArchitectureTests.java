package vn.oks;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Runs the architecture rules against the production classes of {@code vn.oks}.
 * <p>
 * Test classes (including the violating fixtures in {@code vn.oks.archfixture}) are not imported. Each rule allows an
 * empty match, because most modules do not have the layer yet; {@link ArchitectureRulesSelfTests} proves the rules fail
 * when they should.
 */
@AnalyzeClasses(packages = "vn.oks", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTests {

    @ArchTest
    static final ArchRule domainIsFrameworkFree = ArchitectureRules.DOMAIN_IS_FRAMEWORK_FREE;

    @ArchTest
    static final ArchRule domainDoesNotDependOnOuterLayers = ArchitectureRules.DOMAIN_DOES_NOT_DEPEND_ON_OUTER_LAYERS;

    @ArchTest
    static final ArchRule applicationIsAdapterAndFrameworkFree =
            ArchitectureRules.APPLICATION_IS_ADAPTER_AND_FRAMEWORK_FREE;

    @ArchTest
    static final ArchRule webAdaptersDoNotUseOutboundAdapters =
            ArchitectureRules.WEB_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS;

    @ArchTest
    static final ArchRule generatedJooqOnlyInOwnModuleOutboundAdapters =
            ArchitectureRules.GENERATED_JOOQ_ONLY_IN_OWN_MODULE_OUTBOUND_ADAPTERS;

    @ArchTest
    static final ArchRule noFieldInjection = ArchitectureRules.NO_FIELD_INJECTION;

    @ArchTest
    static final ArchRule packagesAreNullMarked = ArchitectureRules.PACKAGES_ARE_NULL_MARKED;

    @ArchTest
    static final ArchRule hexagonalLayerPackagesAreAnnotated = ArchitectureRules.HEXAGONAL_LAYER_PACKAGES_ARE_ANNOTATED;

    @ArchTest
    static final ArchRule hexagonal = ArchitectureRules.HEXAGONAL;

    @ArchTest
    static final ArchRule ddd = ArchitectureRules.DDD;

    @ArchTest
    static final ArchRule cachesAreFilledThroughTheLoader = ArchitectureRules.CACHES_ARE_FILLED_THROUGH_THE_LOADER;
}
