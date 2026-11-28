package pt.ua.workwheels.telemetry;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packages = "pt.ua.workwheels", importOptions = ImportOption.DoNotIncludeTests.class)
class TelemetryArchitectureTest {
    @ArchTest
    static final ArchRule domainAndApplicationKnowNoFrameworkOrTransport =
            noClasses()
                    .that()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.telemetry.domain..",
                            "pt.ua.workwheels.telemetry.application..",
                            "pt.ua.workwheels.telemetry.api..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "org.springframework..",
                            "org.eclipse.paho..",
                            "jakarta.persistence..",
                            "tools.jackson..",
                            "java.sql..",
                            "pt.ua.workwheels.telemetry.adapter..",
                            "pt.ua.workwheels.telemetry.config..")
                    .as(
                            "telemetry domain, application and api stay free of Spring, MQTT, JSON and JDBC");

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
                            "pt.ua.workwheels.telemetry.config..")
                    .as("other modules reach telemetry only through telemetry.api");

    @ArchTest
    static final ArchRule telemetryReachesFleetOnlyThroughItsApi =
            noClasses()
                    .that()
                    .resideInAPackage("pt.ua.workwheels.telemetry..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "pt.ua.workwheels.fleet.domain..",
                            "pt.ua.workwheels.fleet.application..",
                            "pt.ua.workwheels.fleet.adapter..",
                            "pt.ua.workwheels.fleet.config..",
                            "pt.ua.workwheels.fleet.web..")
                    .as("telemetry uses fleet.api only");
}
