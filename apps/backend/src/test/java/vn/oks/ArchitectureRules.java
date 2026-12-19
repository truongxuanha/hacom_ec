package vn.oks;

import static com.tngtech.archunit.lang.SimpleConditionEvent.violated;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaPackage;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.library.GeneralCodingRules;
import java.util.Comparator;
import org.jmolecules.archunit.JMoleculesArchitectureRules;
import org.jmolecules.archunit.JMoleculesDddRules;
import org.jspecify.annotations.NullMarked;

/**
 * Architecture rules every module must follow (module layout: {@code domain}, {@code application{command,query,port.out}},
 * {@code adapter{in,out}}).
 * <p>
 * {@link ArchitectureTests} runs them on production classes; {@link ArchitectureRulesSelfTests} runs them on violating
 * fixtures to prove they fail. Each rule allows an empty match: a rule on {@code ..domain..} has nothing to check until a
 * module has a domain.
 */
final class ArchitectureRules {

    /** Root package of the generated jOOQ code; each sub-package is one database schema. */
    private static final String GENERATED_JOOQ = "vn.oks.jooq";

    /** Marks the outbound adapters of a module; the module name is the package segment before it. */
    private static final String OUTBOUND_ADAPTERS = ".adapter.out.";

    private static final String PLATFORM = "platform";

    /** The domain is plain Java: no framework, no persistence and no serialization library. */
    static final ArchRule DOMAIN_IS_FRAMEWORK_FREE = noClasses()
            .that()
            .resideInAPackage("..domain..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "org.springframework..",
                    "jakarta..",
                    "org.jooq..",
                    "tools.jackson..",
                    "com.fasterxml.jackson..",
                    GENERATED_JOOQ + "..")
            .as("domain classes should not depend on Spring, Jakarta, jOOQ, Jackson or generated jOOQ code")
            .allowEmptyShould(true);

    /** Use cases talk to ports, never to adapters, and know nothing about web, jOOQ or job libraries. */
    static final ArchRule APPLICATION_IS_ADAPTER_AND_FRAMEWORK_FREE = noClasses()
            .that()
            .resideInAPackage("..application..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "..adapter..",
                    "org.jooq..",
                    GENERATED_JOOQ + "..",
                    "org.springframework.web..",
                    "jakarta.servlet..",
                    "org.jobrunr..")
            .as("application classes should not depend on adapters, jOOQ, web types or JobRunr")
            .allowEmptyShould(true);

    /** A controller calls the application layer; it never reaches into persistence or other outbound adapters. */
    static final ArchRule WEB_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS = noClasses()
            .that()
            .resideInAPackage("..adapter.in..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("..adapter.out..")
            .as("inbound adapters should not depend on outbound adapters")
            .allowEmptyShould(true);

    /**
     * Each schema has one owner: generated code of schema {@code x} may be used only from {@code x}'s outbound adapters
     * (and from platform for the {@code platform} schema). Without this, a module could read another module's tables and
     * the "no cross-module data access" boundary would exist only on paper.
     */
    static final ArchRule GENERATED_JOOQ_ONLY_IN_OWN_MODULE_OUTBOUND_ADAPTERS = classes()
            .that()
            .resideOutsideOfPackage(GENERATED_JOOQ + "..")
            .should(useGeneratedJooqOnlyOfOwnSchemaFromOutboundAdapters())
            .as("generated jOOQ code of a schema should be used only from that module's outbound adapters")
            .allowEmptyShould(true);

    /** Dependencies come through the constructor, so they are visible and can be final. */
    static final ArchRule NO_FIELD_INJECTION =
            GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION.allowEmptyShould(true);

    /**
     * Every package with classes has a {@code package-info.java} annotated {@code @NullMarked}. NullAway runs with
     * {@code OnlyNullMarked}, and {@code @NullMarked} does not reach sub-packages, so a package without the annotation is
     * silently left unchecked. The generated jOOQ code is the one exception (it is deliberately unmarked); test packages
     * are not imported by {@link ArchitectureTests}.
     */
    static final ArchRule PACKAGES_ARE_NULL_MARKED = classes()
            .that()
            .resideOutsideOfPackage(GENERATED_JOOQ + "..")
            .should(resideInNullMarkedPackage())
            .as("packages should be annotated with @NullMarked")
            .allowEmptyShould(true);

    /**
     * jMolecules hexagonal layering, read from the annotations on {@code package-info.java}:
     * {@code application.command}/{@code application.query} are {@code @PrimaryPort}, {@code application.port.out} is
     * {@code @SecondaryPort}, {@code adapter.in.*} is {@code @PrimaryAdapter} and {@code adapter.out.*} is
     * {@code @SecondaryAdapter}.
     * <p>
     * {@code domain} and the {@code application} root package stay unannotated on purpose. jMolecules treats
     * {@code @Application} as the implementation hidden behind the ports: neither ports nor adapters may touch it, so
     * marking {@code domain} with it would forbid a port from returning a domain object. Types that ports and adapters
     * share (domain objects, read models) therefore live in unannotated packages.
     */
    static final ArchRule HEXAGONAL =
            JMoleculesArchitectureRules.ensureHexagonal().allowEmptyShould(true);

    /** jMolecules DDD rules: aggregates refer to each other by identifier, entities stay inside their aggregate. */
    static final ArchRule DDD = JMoleculesDddRules.all().allowEmptyShould(true);

    private ArchitectureRules() {}

    /**
     * Whether a class in {@code originPackage} may use the generated jOOQ code of {@code schema}.
     * <p>
     * Allowed from the outbound adapters of the module named like the schema, i.e. a package that contains
     * {@code <schema>.adapter.out.} (for {@code vn.oks.identity.adapter.out.persistence} the module is {@code identity};
     * in the fixtures {@code vn.oks.archfixture.identity.adapter.out...}). The platform module may also use the
     * {@code platform} schema from anywhere in its tree. An empty schema stands for the generated catalog class, which
     * reaches every schema and is therefore never allowed.
     */
    static boolean mayUseGeneratedJooq(String originPackage, String schema) {
        String origin = originPackage + ".";
        if (schema.equals(PLATFORM) && origin.startsWith("vn.oks.platform.")) {
            return true;
        }
        int adapters = origin.indexOf(OUTBOUND_ADAPTERS);
        if (adapters < 0) {
            return false;
        }
        String module = origin.substring(origin.lastIndexOf('.', adapters - 1) + 1, adapters);
        return !module.isEmpty() && module.equals(schema);
    }

    private static ArchCondition<JavaClass> useGeneratedJooqOnlyOfOwnSchemaFromOutboundAdapters() {
        return new ArchCondition<>("use generated jOOQ code only of their own schema from outbound adapters") {
            @Override
            public void check(JavaClass origin, ConditionEvents events) {
                for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                    String targetPackage = dependency.getTargetClass().getPackageName();
                    if (!isGeneratedJooq(targetPackage)) {
                        continue;
                    }
                    String schema = schemaOf(targetPackage);
                    if (!mayUseGeneratedJooq(origin.getPackageName(), schema)) {
                        events.add(violated(
                                origin,
                                dependency.getDescription() + " (generated jOOQ code of schema '" + schema
                                        + "' may only be used from vn.oks." + schema + ".adapter.out..)"));
                    }
                }
            }
        };
    }

    private static boolean isGeneratedJooq(String packageName) {
        return packageName.equals(GENERATED_JOOQ) || packageName.startsWith(GENERATED_JOOQ + ".");
    }

    /** The schema is the package segment right below the jOOQ root; the root itself (catalog) has none. */
    private static String schemaOf(String generatedJooqPackage) {
        if (generatedJooqPackage.equals(GENERATED_JOOQ)) {
            return "";
        }
        String relative = generatedJooqPackage.substring(GENERATED_JOOQ.length() + 1);
        int end = relative.indexOf('.');
        return end < 0 ? relative : relative.substring(0, end);
    }

    private static ArchCondition<JavaClass> resideInNullMarkedPackage() {
        return new ArchCondition<>("reside in a package annotated with @NullMarked") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                JavaPackage javaPackage = item.getPackage();
                if (javaPackage.isAnnotatedWith(NullMarked.class) || !isFirstClassOf(javaPackage, item)) {
                    return;
                }
                events.add(violated(
                        item,
                        "Package " + javaPackage.getName()
                                + " is not annotated with @NullMarked: add a package-info.java,"
                                + " otherwise NullAway skips every class in it"));
            }
        };
    }

    /** Picks one class per package (the first by name) so a package is reported once, not once per class. */
    private static boolean isFirstClassOf(JavaPackage javaPackage, JavaClass candidate) {
        return javaPackage.getClasses().stream()
                .map(JavaClass::getName)
                .min(Comparator.naturalOrder())
                .filter(candidate.getName()::equals)
                .isPresent();
    }
}
