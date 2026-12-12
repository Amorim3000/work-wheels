package pt.ua.workwheels.support;

import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Test-only verification connection (WW-22 test design, "separate verification connection"): the
 * application's own database role (no BYPASSRLS), but a new connection outside the application's
 * pool that opens with {@code app.cross_organization = on}. Tests use it to write fixtures and read
 * persisted rows across organizations; the application never sees this setting.
 */
public final class SystemJdbc {
    private SystemJdbc() {}

    public static JdbcClient client(Environment environment) {
        String url = environment.getRequiredProperty("spring.datasource.url");
        String options = "options=-c%20app.cross_organization%3Don";
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(
                        url + (url.contains("?") ? "&" : "?") + options,
                        environment.getRequiredProperty("spring.datasource.username"),
                        environment.getRequiredProperty("spring.datasource.password"));
        return JdbcClient.create(dataSource);
    }
}
