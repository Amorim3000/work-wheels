package pt.ua.workwheels.reporting;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Boundaries of the reporting module (ADR 0001, components.md: "public module APIs only;
 * read-only"): a pure domain, only the read interfaces of other modules, and no module depends on
 * reporting.
 */
@AnalyzeClasses(packages = "pt.ua.workwheels", importOptions = ImportOption.DoNotIncludeTests.class)
class ReportingArchitectureTest {
    @ArchTest
    static final ArchRule reportingDomainHasNoFrameworkDependencies =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.reporting.domain..")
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
    static final ArchRule reportingDomainDependsOnNoOtherModule =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.reporting.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.fleet..",
                            "pt.ua.workwheels.maintenance..",
                            "pt.ua.workwheels.organization..",
                            "pt.ua.workwheels.telemetry..",
                            "pt.ua.workwheels.reporting.application..",
                            "pt.ua.workwheels.reporting.adapter..",
                            "pt.ua.workwheels.reporting.config..");

    @ArchTest
    static final ArchRule reportingUsesOnlyTheApiPackagesOfOtherModules =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.reporting..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.fleet.domain..",
                            "pt.ua.workwheels.fleet.application..",
                            "pt.ua.workwheels.fleet.adapter..",
                            "pt.ua.workwheels.maintenance.domain..",
                            "pt.ua.workwheels.maintenance.application..",
                            "pt.ua.workwheels.maintenance.adapter..",
                            "pt.ua.workwheels.maintenance.config..",
                            "pt.ua.workwheels.telemetry.domain..",
                            "pt.ua.workwheels.telemetry.application..",
                            "pt.ua.workwheels.telemetry.adapter..",
                            "pt.ua.workwheels.organization",
                            "pt.ua.workwheels.booking.domain..",
                            "pt.ua.workwheels.booking.application..",
                            "pt.ua.workwheels.booking.adapter..",
                            "pt.ua.workwheels.billing.domain..",
                            "pt.ua.workwheels.billing.application..",
                            "pt.ua.workwheels.billing.adapter..");

    /** Read-only: the interfaces that carry writes or system-scope operations are off limits. */
    @ArchTest
    static final ArchRule reportingNeverReachesAWriteOrSystemScopeInterface =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.reporting..")
                    .should()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("pt.ua.workwheels.fleet.api.FleetApi")
                    .orShould()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("pt.ua.workwheels.maintenance.api.MaintenanceApi")
                    .orShould()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("pt.ua.workwheels.organization.api.MembershipService")
                    .orShould()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("pt.ua.workwheels.organization.api.UseRulesApi")
                    .because("reporting is read-only and runs in the caller's tenant scope");

    @ArchTest
    static final ArchRule noModuleDependsOnReporting =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("pt.ua.workwheels.reporting..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("pt.ua.workwheels.reporting..");

    /** WW-117: what a caller may see comes from iam, never from the database tenant scope. */
    @ArchTest
    static final ArchRule reportingNeverUsesTheDatabaseScopeAsAuthorization =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.reporting..")
                    .should()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("pt.ua.workwheels.organization.api.TenantContext");

    @ArchTest
    static final ArchRule theDashboardsDoNotDependOnEachOther =
            noClasses()
                    .that()
                    .haveSimpleNameStartingWith("TechnicalMetrics")
                    .and()
                    .resideInAPackage("pt.ua.workwheels.reporting..")
                    .should()
                    .dependOnClassesThat()
                    .haveSimpleNameStartingWith("FleetDashboard")
                    .orShould()
                    .dependOnClassesThat()
                    .haveSimpleName("TicketPanel");
}
