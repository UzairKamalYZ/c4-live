package io.archlens.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.base.DescribedPredicate.alwaysTrue;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Dogfooding: the same rules ArchLens reports as drift in other repos are enforced on ArchLens.
 */
@AnalyzeClasses(packages = "io.archlens", importOptions = ImportOption.DoNotIncludeTests.class)
class HexagonalArchitectureTest {

    private static final String[] FRAMEWORKS = {
            "org.springframework..", "jakarta..", "javax.persistence..", "com.fasterxml.jackson..",
            "org.hibernate..", "com.anthropic..", "io.micrometer..", "org.slf4j.."
    };

    @ArchTest
    static final ArchRule hexagonal_layers = onionArchitecture()
            .domainModels("io.archlens.domain..")
            .domainServices("io.archlens.domain..")
            .applicationServices("io.archlens.application..")
            .adapter("web", "io.archlens.adapter.in.web..")
            .adapter("persistence", "io.archlens.adapter.out.persistence..")
            .adapter("github", "io.archlens.adapter.out.github..")
            .adapter("analysis", "io.archlens.adapter.out.analysis..")
            .adapter("llm", "io.archlens.adapter.out.llm..")
            .adapter("json", "io.archlens.adapter.out.json..")
            .adapter("metrics", "io.archlens.adapter.out.metrics..")
            .adapter("compiler", "io.archlens.adapter.out.compiler..")
            .adapter("cache", "io.archlens.adapter.out.cache..")
            .withOptionalLayers(true)
            // the composition root wires everything together and is the only exemption
            .ignoreDependency(resideInAPackage("io.archlens.config.."), alwaysTrue());

    @ArchTest
    static final ArchRule domain_is_framework_free = noClasses()
            .that().resideInAPackage("io.archlens.domain..")
            .should().dependOnClassesThat().resideInAnyPackage(FRAMEWORKS)
            .as("domain must not depend on frameworks");

    @ArchTest
    static final ArchRule application_is_framework_free = noClasses()
            .that().resideInAPackage("io.archlens.application..")
            .should().dependOnClassesThat().resideInAnyPackage(FRAMEWORKS)
            .as("application layer must not depend on frameworks");

    @ArchTest
    static final ArchRule nothing_depends_on_config = noClasses()
            .that().resideOutsideOfPackage("io.archlens.config..")
            .and().doNotHaveSimpleName("ArchLensApplication")
            .should().dependOnClassesThat().resideInAPackage("io.archlens.config..")
            .as("only the composition root knows the composition root");

    @ArchTest
    static final ArchRule outbound_ports_are_interfaces = classes()
            .that().resideInAPackage("io.archlens.application.port..")
            .and().areTopLevelClasses()
            .should().beInterfaces()
            .as("ports must be interfaces");

    @ArchTest
    static final ArchRule adapters_implement_ports_not_reverse = noClasses()
            .that().resideInAPackage("io.archlens.application.port..")
            .should().dependOnClassesThat().resideInAPackage("io.archlens.adapter..")
            .as("ports must not depend on adapters");

    @ArchTest
    static final ArchRule controllers_only_talk_to_inbound_ports = noClasses()
            .that().resideInAPackage("io.archlens.adapter.in..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "io.archlens.application.service..", "io.archlens.application.port.out..")
            .as("inbound adapters call use cases through inbound ports only");

    @ArchTest
    static final ArchRule no_cycles_between_domain_modules = slices()
            .matching("io.archlens.domain.(*)..")
            .should().beFreeOfCycles();

    @ArchTest
    static final ArchRule no_cycles_between_adapters = slices()
            .matching("io.archlens.adapter.(*).(*)..")
            .should().beFreeOfCycles();
}
