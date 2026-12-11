package pt.ua.workwheels.maintenance;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Module boundaries of the maintenance module (AGENTS.md, ADR 0001, specification Table 4.4): a
 * pure domain, and every other module is reached only through its api package.
 */
@AnalyzeClasses(packages = "pt.ua.workwheels", importOptions = ImportOption.DoNotIncludeTests.class)
class MaintenanceArchitectureTest {
    @ArchTest
    static final ArchRule maintenanceDomainHasNoFrameworkDependencies =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.maintenance.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "org.springframework..",
                            "jakarta.persistence..",
                            "jakarta.validation..",
                            "org.hibernate..",
                            "org.eclipse.paho..",
                            "com.fasterxml.jackson..",
                            "tools.jackson..",
                            "java.sql..");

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
    static final ArchRule maintenanceUsesOnlyTheApiOfFleetTelemetryAndOrganization =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.maintenance..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.fleet.domain..",
                            "pt.ua.workwheels.fleet.application..",
                            "pt.ua.workwheels.fleet.adapter..",
                            "pt.ua.workwheels.telemetry.domain..",
                            "pt.ua.workwheels.telemetry.application..",
                            "pt.ua.workwheels.telemetry.adapter..",
                            "pt.ua.workwheels.telemetry.config..",
                            "pt.ua.workwheels.organization")
                    .because(
                            "the fault categories must be reused through telemetry.api, not forked");

    @ArchTest
    static final ArchRule telemetryAndFleetDoNotDependOnMaintenanceInternals =
            noClasses()
                    .that()
                    .resideInAnyPackage("pt.ua.workwheels.telemetry..", "pt.ua.workwheels.fleet..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.maintenance.domain..",
                            "pt.ua.workwheels.maintenance.application..",
                            "pt.ua.workwheels.maintenance.adapter..");
}
