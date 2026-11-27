package pt.ua.workwheels.fleet.adapter.web;

import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.workwheels.fleet.application.VehicleService;
import pt.ua.workwheels.iam.BrowserSecurityConfiguration;
import pt.ua.workwheels.iam.SecurityConfiguration;
import pt.ua.workwheels.support.InMemoryMemberships;

/**
 * Organization scope for identities holding several roles: FLEET_MANAGER wins, otherwise the
 * CLIENT_MANAGER organization.
 */
@WebMvcTest(controllers = VehicleController.class)
@Import({
    SecurityConfiguration.class,
    BrowserSecurityConfiguration.class,
    InMemoryMemberships.class
})
class VehicleScopeMultiRoleTest {
    private static final UUID HOSPITAL_DA_RIA =
            UUID.fromString("c5a995de-49f9-4541-9e48-57186f68e851");

    @Autowired private MockMvc mvc;
    @MockitoBean private VehicleService vehicles;
    @MockitoBean private JwtDecoder jwtDecoder;

    private org.springframework.test.web.servlet.request.RequestPostProcessor as(
            String subject, String... authorities) {
        return jwt().jwt(token -> token.subject(subject))
                .authorities(
                        java.util.Arrays.stream(authorities)
                                .<org.springframework.security.core.GrantedAuthority>map(
                                        SimpleGrantedAuthority::new)
                                .toList());
    }

    @Test
    void fleetManagerThatIsAlsoClientManagerSeesEveryOrganization() throws Exception {
        given(vehicles.list(isNull())).willReturn(List.of());

        mvc.perform(
                        get("/api/v1/vehicles")
                                .with(
                                        as(
                                                InMemoryMemberships.FLEET_AND_CLIENT_MANAGER,
                                                "ROLE_FLEET_MANAGER",
                                                "ROLE_CLIENT_MANAGER")))
                .andExpect(status().isOk());

        verify(vehicles).list(isNull());
    }

    @Test
    void clientManagerThatIsAlsoEmployeeIsScopedToTheClientManagerOrganization() throws Exception {
        given(vehicles.list(HOSPITAL_DA_RIA)).willReturn(List.of());

        mvc.perform(
                        get("/api/v1/vehicles")
                                .with(
                                        as(
                                                InMemoryMemberships.CLIENT_MANAGER_AND_EMPLOYEE,
                                                "ROLE_EMPLOYEE",
                                                "ROLE_CLIENT_MANAGER")))
                .andExpect(status().isOk());

        verify(vehicles).list(HOSPITAL_DA_RIA);
    }

    @Test
    void anEmployeeRoleAloneNeverReachesTheInventoryEvenWithAClientManagerMembershipStored()
            throws Exception {
        mvc.perform(
                        get("/api/v1/vehicles")
                                .with(
                                        as(
                                                InMemoryMemberships.CLIENT_MANAGER_AND_EMPLOYEE,
                                                "ROLE_EMPLOYEE")))
                .andExpect(status().isForbidden());
    }
}
