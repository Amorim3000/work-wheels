package pt.ua.workwheels.billing;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Billing owns its ledger and provider port; it does not read booking internals or tables. */
@AnalyzeClasses(packages = "pt.ua.workwheels", importOptions = ImportOption.DoNotIncludeTests.class)
class BillingArchitectureTest {
    @ArchTest
    static final ArchRule billingDomainHasNoFrameworkOrPersistenceDependencies =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.billing.domain..")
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
    static final ArchRule billingDomainDoesNotDependOnOuterLayers =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.billing.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.billing.application..",
                            "pt.ua.workwheels.billing.adapter..");

    @ArchTest
    static final ArchRule billingDoesNotDependOnBookingOrReadItsTables =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.billing..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage("pt.ua.workwheels.booking..");

    @ArchTest
    static final ArchRule bookingDependsOnBillingApiOnly =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.booking..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.billing.application..",
                            "pt.ua.workwheels.billing.domain..",
                            "pt.ua.workwheels.billing.adapter..");
}
