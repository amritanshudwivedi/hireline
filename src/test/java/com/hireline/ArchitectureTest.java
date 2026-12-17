package com.hireline;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Enforces the light-hexagonal rule from CLAUDE.md: dependencies point inward.
 * core knows nothing of frameworks or adapters; app uses ports, never adapters directly.
 */
@AnalyzeClasses(packages = "com.hireline", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule coreIsPlainJava = noClasses()
            .that().resideInAPackage("com.hireline.core..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.hireline.adapter..", "com.hireline.app..", "org.springframework..")
            .because("core holds the business rules and must stay framework-free");

    @ArchTest
    static final ArchRule appDoesNotUseAdapters = noClasses()
            .that().resideInAPackage("com.hireline.app..")
            .should().dependOnClassesThat().resideInAPackage("com.hireline.adapter..")
            .because("use cases talk to ports; Spring wires in the adapters")
            .allowEmptyShould(true); // no app classes until Phase 2
}
