package pt.ua.workwheels.booking;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Booking owns trip rules; other modules see only its published api. */
@AnalyzeClasses(packages = "pt.ua.workwheels", importOptions = ImportOption.DoNotIncludeTests.class)
class BookingArchitectureTest {
    @ArchTest
    static final ArchRule bookingDomainHasNoFrameworkOrPersistenceDependencies =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.booking.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "org.springframework..",
                            "jakarta.persistence..",
                            "jakarta.validation..",
                            "org.hibernate..",
                            "java.sql..",
                            "com.fasterxml.jackson..",
                            "tools.jackson..");

    @ArchTest
    static final ArchRule bookingDomainDoesNotDependOnOuterLayers =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.booking.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.booking.application..",
                            "pt.ua.workwheels.booking.adapter..");

    @ArchTest
    static final ArchRule otherModulesUseOnlyBookingApi =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("pt.ua.workwheels.booking..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.booking.domain..",
                            "pt.ua.workwheels.booking.application..",
                            "pt.ua.workwheels.booking.adapter..");

    @ArchTest
    static final ArchRule bookingUsesOnlyPublishedApisOfItsNeighborModules =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.booking..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.billing.application..",
                                    "pt.ua.workwheels.billing.domain..",
                            "pt.ua.workwheels.billing.adapter..",
                                    "pt.ua.workwheels.fleet.application..",
                            "pt.ua.workwheels.fleet.domain..", "pt.ua.workwheels.fleet.adapter..",
                            "pt.ua.workwheels.organization.domain..",
                                    "pt.ua.workwheels.organization.application..",
                            "pt.ua.workwheels.organization.adapter..",
                                    "pt.ua.workwheels.telemetry.application..",
                            "pt.ua.workwheels.telemetry.domain..",
                                    "pt.ua.workwheels.telemetry.adapter..",
                            "pt.ua.workwheels.maintenance.application..",
                                    "pt.ua.workwheels.maintenance.domain..",
                            "pt.ua.workwheels.maintenance.adapter..",
                                    "pt.ua.workwheels.reporting..");

    @ArchTest
    static final ArchRule bookingDelegatesReturnCapacityAdmissionThroughFleet =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.booking..")
                    .should()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("pt.ua.workwheels.organization.api.HubCapacity")
                    .because(
                            "booking may display advisory alternatives, but Fleet owns the vehicle lock and calls the shared hub-capacity decision");
}
