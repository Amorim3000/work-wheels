package pt.ua.workwheels;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import pt.ua.workwheels.maintenance.api.VehicleBookingsQuery;
import pt.ua.workwheels.organization.api.PersonBookingsPort;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * Ports that are optional until booking exists are skipped silently when no bean implements them.
 * An implementation in production code that Spring does not register would pass the ArchUnit rules
 * and do nothing, so every implemented port must be an active bean.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class OptionalPortWiringIT {
    @Autowired private ApplicationContext context;

    @Test
    void everyImplementedOptionalPortIsAnActiveBean() {
        var production =
                new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                        .importPackages("pt.ua.workwheels");
        for (Class<?> port :
                new Class<?>[] {PersonBookingsPort.class, VehicleBookingsQuery.class}) {
            boolean implemented =
                    production.stream().anyMatch(c -> !abstractType(c) && c.isAssignableTo(port));
            if (implemented) {
                assertThat(context.getBeanNamesForType(port))
                        .as("%s is implemented but no bean provides it", port.getSimpleName())
                        .isNotEmpty();
            }
        }
    }

    private static boolean abstractType(JavaClass type) {
        return type.isInterface()
                || type.getModifiers()
                        .contains(com.tngtech.archunit.core.domain.JavaModifier.ABSTRACT);
    }
}
