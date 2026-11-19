package pt.ua.workwheels;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class ApplicationContextIT {
    @Test
    void contextLoads() {
        // Walking-skeleton integration smoke check; adapter tests come with their stories.
    }
}
