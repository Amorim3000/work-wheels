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

    // WW-105 (F12 option A, XD-16): organization enforces the capacity rule and fleet supplies the
    // counts through organization.api.HubOccupancy, so the arrow is fleet -> organization.api only.
    @ArchTest
    static final ArchRule organizationDoesNotDependOnFleet =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.organization..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("pt.ua.workwheels.fleet..")
                    .because(
                            "Table 4.4: fleet depends on organization.api, never the reverse; the counts come through HubOccupancy");

    @ArchTest
    static final ArchRule organizationDomainHasNoFrameworkDependencies =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.organization.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "org.springframework..",
                            "jakarta.persistence..",
                            "jakarta.validation..",
                            "org.hibernate..",
                            "com.fasterxml.jackson..",
                            "tools.jackson..",
                            "pt.ua.workwheels.organization.application..",
                            "pt.ua.workwheels.organization.adapter..");

    @ArchTest
    static final ArchRule otherModulesDoNotReachOrganizationInternals =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("pt.ua.workwheels.organization..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.organization.domain..",
                            "pt.ua.workwheels.organization.application..",
                            "pt.ua.workwheels.organization.adapter..",
                            "pt.ua.workwheels.organization.web..")
                    .because("ADR 0001: modules expose only their api package");

    @ArchTest
    static final ArchRule applicationLayersDoNotDependOnAdapters =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels..application..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("pt.ua.workwheels..adapter..")
                    .because("application code reaches persistence and the web through ports");
}
