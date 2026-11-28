package pt.ua.workwheels;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Module boundaries from AGENTS.md: pure domain, and other modules reach fleet only through
 * fleet.api.
 */
@AnalyzeClasses(packages = "pt.ua.workwheels", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest
    static final ArchRule fleetDomainHasNoFrameworkDependencies =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.fleet.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "org.springframework..",
                            "jakarta.persistence..",
                            "jakarta.validation..",
                            "org.hibernate..",
                            "org.eclipse.paho..",
                            "com.fasterxml.jackson..",
                            "tools.jackson..");

    @ArchTest
    static final ArchRule fleetDomainDoesNotDependOnOuterLayers =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.fleet.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.fleet.application..",
                            "pt.ua.workwheels.fleet.adapter..");

    @ArchTest
    static final ArchRule otherModulesUseOnlyFleetApi =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("pt.ua.workwheels.fleet..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.fleet.domain..",
                            "pt.ua.workwheels.fleet.application..",
                            "pt.ua.workwheels.fleet.adapter..");

    @ArchTest
    static final ArchRule otherModulesUseOnlyOrganizationApi =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("pt.ua.workwheels.organization..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage("pt.ua.workwheels.organization")
                    .because(
                            "ADR 0001: modules expose only their api package; the membership port lives in organization.api");
}
