package pt.ua.workwheels.acceptance;

import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pt.ua.workwheels.organization.IdentityProviderDoubles;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.StubIdentityProvider;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * Boots the real application on a random port; scenarios talk to it over HTTP. Only the external
 * identity provider and the mail sender are doubles ({@link IdentityProviderDoubles}).
 */
@CucumberContextConfiguration
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
public class CucumberSpringConfiguration implements IdentityProviderDoubles {
    /** WW-85: the provider side of a browser sign-in, so that scenarios use the real callback. */
    static final StubIdentityProvider SIGN_IN = new StubIdentityProvider();

    @DynamicPropertySource
    static void signIn(DynamicPropertyRegistry registry) {
        SIGN_IN.register(registry);
    }
}
