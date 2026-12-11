package pt.ua.workwheels;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Module boundaries from AGENTS.md: pure domain, and other modules reach fleet, maintenance and
 * telemetry only through their api package (maintenance and telemetry rules: WW-35 review L5).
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

    /** PROTOTYPE (ARCH-08): Table 4.4 lets fleet depend only on organization. */
    @ArchTest
    static final ArchRule fleetNeverDependsOnMaintenanceOrBooking =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.fleet..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage("pt.ua.workwheels.maintenance..", "pt.ua.workwheels.booking..")
                    .because("components.md Table 4.4: fleet depends only on organization");

    private static final String[] FRAMEWORKS = {
        "org.springframework..",
        "jakarta.persistence..",
        "jakarta.validation..",
        "org.hibernate..",
        "org.eclipse.paho..",
        "com.fasterxml.jackson..",
        "tools.jackson..",
        "org.slf4j.."
    };

    @ArchTest
    static final ArchRule maintenanceDomainHasNoFrameworkDependencies =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.maintenance.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(FRAMEWORKS);

    @ArchTest
    static final ArchRule maintenanceDomainDoesNotDependOnOuterLayers =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.maintenance.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.maintenance.application..",
                            "pt.ua.workwheels.maintenance.adapter..",
                            "pt.ua.workwheels.maintenance.config..");

    @ArchTest
    static final ArchRule maintenanceApplicationDoesNotDependOnAdapters =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.maintenance.application..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("pt.ua.workwheels.maintenance.adapter..");

    @ArchTest
    static final ArchRule otherModulesUseOnlyMaintenanceApi =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("pt.ua.workwheels.maintenance..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.maintenance.domain..",
                            "pt.ua.workwheels.maintenance.application..",
                            "pt.ua.workwheels.maintenance.adapter..",
                            "pt.ua.workwheels.maintenance.config..");

    @ArchTest
    static final ArchRule otherModulesUseOnlyTelemetryApi =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("pt.ua.workwheels.telemetry..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.telemetry.domain..",
                            "pt.ua.workwheels.telemetry.application..",
                            "pt.ua.workwheels.telemetry.adapter..",
                            "pt.ua.workwheels.telemetry.config..");
}
