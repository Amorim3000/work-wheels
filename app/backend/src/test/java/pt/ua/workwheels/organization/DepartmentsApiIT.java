package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-22 through the real security chain, the real membership service (no in-memory replacement),
 * row-level security and PostgreSQL (contracts/departments-api.md). Every test creates its own
 * organizations; persisted rows are checked through a system-scope read.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class DepartmentsApiIT {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private OrganizationFixtures db;
    private Org a;
    private Org b;
    private String managerA;
    private String managerB;

    @BeforeEach
    void organizations() {
        db = new OrganizationFixtures(jdbc, tx);
        a = db.client("Client A");
        b = db.client("Client B");
        managerA =
                db.member(
                        "cm-a-" + UUID.randomUUID(),
                        a.id(),
                        a.defaultDepartment(),
                        Role.CLIENT_MANAGER);
        managerB =
                db.member(
                        "cm-b-" + UUID.randomUUID(),
                        b.id(),
                        b.defaultDepartment(),
                        Role.CLIENT_MANAGER);
    }

    private static String cm(String subject) {
        return TestTokens.token(subject, "work-wheels-client-manager");
    }

    private MockHttpServletResponse send(
            MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private static String code(MockHttpServletResponse response) throws Exception {
        return JsonPath.read(response.getContentAsString(), "$.code");
    }

    private MockHttpServletResponse create(String token, String name) throws Exception {
        return send(
                post("/api/v1/departments"),
                token,
                "{\"name\":" + (name == null ? "null" : "\"" + name + "\"") + "}");
    }

    private MockHttpServletResponse place(
            String token, String subject, UUID department, String roles) throws Exception {
        return send(
                put("/api/v1/memberships/" + subject),
                token,
                "{\"departmentId\":\"" + department + "\",\"roles\":" + roles + "}");
    }

    // ---- AC1 departments ----

    @Test
    void aClientManagerCreatesADepartmentInHisOrganizationAndListsOnlyThose() throws Exception {
        var created = create(cm(managerA), "  Cardiology ");
        assertThat(created.getStatus()).isEqualTo(201);
        assertThat((String) JsonPath.read(created.getContentAsString(), "$.name"))
                .isEqualTo("Cardiology");
        assertThat((Boolean) JsonPath.read(created.getContentAsString(), "$.isDefault")).isFalse();
        create(cm(managerB), "Radiology");

        var list = send(get("/api/v1/departments"), cm(managerA), null);
        assertThat(list.getStatus()).isEqualTo(200);
        List<String> names = JsonPath.read(list.getContentAsString(), "$[*].name");
        assertThat(names).containsExactly("Cardiology", "General");
        UUID id = UUID.fromString(JsonPath.read(created.getContentAsString(), "$.id"));
        assertThat(
                        db.system(() ->
                                jdbc.sql("SELECT organization_id FROM department WHERE id = ?")
                                        .param(id)
                                        .query(UUID.class)
                                        .single()))
                .isEqualTo(a.id());
    }

    @Test
    void theOrganizationInTheBodyIsNeverUsed() throws Exception {
        var created =
                send(
                        post("/api/v1/departments"),
                        cm(managerA),
                        "{\"name\":\"Oncology\",\"organizationId\":\"" + b.id() + "\"}");
        assertThat(created.getStatus()).isEqualTo(201);
        UUID id = UUID.fromString(JsonPath.read(created.getContentAsString(), "$.id"));
        assertThat(
                        db.system(() ->
                                jdbc.sql("SELECT organization_id FROM department WHERE id = ?")
                                        .param(id)
                                        .query(UUID.class)
                                        .single()))
                .isEqualTo(a.id());
    }

    @Test
    void aNameThatDiffersOnlyByCaseOrSpacesIsADuplicateAndNothingIsWritten() throws Exception {
        assertThat(create(cm(managerA), "Pediatrics").getStatus()).isEqualTo(201);
        var duplicate = create(cm(managerA), " PEDIATRICS ");
        assertThat(duplicate.getStatus()).isEqualTo(409);
        assertThat(code(duplicate)).isEqualTo("DEPARTMENT_EXISTS");
        assertThat(departmentsOf(a.id())).isEqualTo(2);
        // The same name in another organization is not a duplicate.
        assertThat(create(cm(managerB), "Pediatrics").getStatus()).isEqualTo(201);
    }

    @Test
    void anInvalidNameIs422AndNothingIsWritten() throws Exception {
        for (String name : new String[] {null, "", "   ", "x".repeat(121)}) {
            var response = create(cm(managerA), name);
            assertThat(response.getStatus()).as(String.valueOf(name)).isEqualTo(422);
            assertThat(code(response)).isEqualTo("VALIDATION_FAILED");
            List<String> fields = JsonPath.read(response.getContentAsString(), "$.fields[*].field");
            assertThat(fields).containsExactly("name");
        }
        assertThat(create(cm(managerA), "y".repeat(120)).getStatus()).isEqualTo(201);
        assertThat(departmentsOf(a.id())).isEqualTo(2);
    }

    @Test
    void aNewDepartmentStartsWithTheOrganizationsAllocatedVehiclesAsQuota() throws Exception {
        // WW-23 contract (DEC-20): initial quota = F, read under the organization lock.
        new pt.ua.workwheels.support.HubFixtures(jdbc, tx).vehicle(a.id(), "AVAILABLE", true, null);
        var created = create(cm(managerA), "Logistics");
        UUID id = UUID.fromString(JsonPath.read(created.getContentAsString(), "$.id"));
        assertThat(
                        db.system(() ->
                                jdbc.sql("SELECT quota FROM department WHERE id = ?")
                                        .param(id)
                                        .query(Integer.class)
                                        .single()))
                .isEqualTo(1);
    }

    @Test
    void twoConcurrentCreationsOfTheSameNameLeaveExactlyOne() throws Exception {
        // C-22-02: the case-insensitive unique index decides; the loser gets DEPARTMENT_EXISTS.
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<MockHttpServletResponse> call =
                () -> {
                    start.await();
                    return create(cm(managerA), "Concurrent");
                };
        try {
            Future<MockHttpServletResponse> one = pool.submit(call);
            Future<MockHttpServletResponse> two =
                    pool.submit(() -> {
                        start.await();
                        return create(cm(managerA), "CONCURRENT");
                    });
            start.countDown();
            List<Integer> statuses = List.of(one.get().getStatus(), two.get().getStatus());
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(departmentsOf(a.id())).isEqualTo(2);
    }

    @Test
    void onlyAClientManagerReachesTheseRoutes() throws Exception {
        String employee = db.member(a.id(), a.defaultDepartment(), Role.EMPLOYEE);
        for (String token :
                new String[] {
                    TestTokens.token(employee, "work-wheels-employee"),
                    TestTokens.fleetManager(),
                    TestTokens.admin()
                }) {
            assertThat(send(get("/api/v1/departments"), token, null).getStatus()).isEqualTo(403);
            assertThat(send(get("/api/v1/memberships"), token, null).getStatus()).isEqualTo(403);
            assertThat(create(token, "Forbidden").getStatus()).isEqualTo(403);
        }
        assertThat(departmentsOf(a.id())).isEqualTo(1);
    }

    // ---- AC2/AC3 placement ----

    @Test
    void placingAPersonAddsEmployeeInTheDepartmentAndIsIdempotent() throws Exception {
        UUID cardiology = db.department(a.id(), "Cardiology");
        String person = db.member(a.id(), a.defaultDepartment(), Role.EMPLOYEE);

        var first = place(cm(managerA), person, cardiology, "[\"EMPLOYEE\"]");
        assertThat(first.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(first.getContentAsString(), "$.departmentName"))
                .isEqualTo("Cardiology");
        assertThat(db.rows(person)).containsExactly("EMPLOYEE:" + cardiology);

        var again = place(cm(managerA), person, cardiology, "[\"EMPLOYEE\"]");
        assertThat(again.getStatus()).isEqualTo(200);
        assertThat(db.rows(person)).containsExactly("EMPLOYEE:" + cardiology);
    }

    @Test
    void aClientManagerMakesAnotherClientManagerAlsoAnEmployeeKeepingOneDepartment()
            throws Exception {
        UUID cardiology = db.department(a.id(), "Cardiology");
        String colleague = db.member(a.id(), a.defaultDepartment(), Role.CLIENT_MANAGER);
        var response = place(cm(managerA), colleague, cardiology, "[\"EMPLOYEE\"]");
        assertThat(response.getStatus()).isEqualTo(200);
        List<String> roles = JsonPath.read(response.getContentAsString(), "$.roles");
        assertThat(roles).containsExactly("CLIENT_MANAGER", "EMPLOYEE");
        assertThat(db.rows(colleague))
                .containsExactly("CLIENT_MANAGER:" + cardiology, "EMPLOYEE:" + cardiology);
    }

    @Test
    void removingEmployeeFromSomeoneWithAnotherRoleKeepsTheOtherRole() throws Exception {
        String colleague =
                db.member(a.id(), a.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);
        var response = place(cm(managerA), colleague, a.defaultDepartment(), "[]");
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(db.rows(colleague)).containsExactly("CLIENT_MANAGER:" + a.defaultDepartment());
    }

    @Test
    void aBrowserSessionLosesEmployeeOnItsNextRequestAfterTheRoleIsRemoved() throws Exception {
        // FR-008 through the BFF session chain (ProvisionedSessionFilter): the same session, before
        // and after the change, with no new sign-in. The acceptance suite cannot open a real
        // session.
        String paula = db.member(a.id(), a.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);
        var session = new org.springframework.mock.web.MockHttpSession();
        var signedIn = sessionOf(paula, "work-wheels-client-manager", "work-wheels-employee");
        assertThat(
                        mvc.perform(get("/api/v1/demo/employee").with(signedIn).session(session))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(200);

        assertThat(place(cm(managerA), paula, a.defaultDepartment(), "[]").getStatus())
                .isEqualTo(200);

        assertThat(
                        mvc.perform(get("/api/v1/demo/employee").with(signedIn).session(session))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(403);
        assertThat(
                        mvc.perform(get("/api/v1/demo/client").with(signedIn).session(session))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(200);
    }

    @Autowired
    private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
            registrations;

    /** What the BFF session holds after a real sign-in (as in BrowserSessionTest). */
    private org.springframework.test.web.servlet.request.RequestPostProcessor sessionOf(
            String subject, String... groups) {
        return org.springframework.security.test.web.servlet.request
                .SecurityMockMvcRequestPostProcessors.oidcLogin()
                .clientRegistration(registrations.findByRegistrationId("authentik"))
                .oidcUser(
                        new org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser(
                                List.of(
                                        new org.springframework.security.core.authority
                                                .SimpleGrantedAuthority("OIDC_USER")),
                                new org.springframework.security.oauth2.core.oidc.OidcIdToken(
                                        "id-token",
                                        java.time.Instant.now(),
                                        java.time.Instant.now().plusSeconds(60),
                                        java.util.Map.of(
                                                "sub", subject, "groups", List.of(groups)))));
    }

    @Test
    void removingTheOnlyRoleIsRefusedAndChangesNothing() throws Exception {
        String person = db.member(a.id(), a.defaultDepartment(), Role.EMPLOYEE);
        var response = place(cm(managerA), person, a.defaultDepartment(), "[]");
        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(code(response)).isEqualTo("LAST_ROLE");
        assertThat(db.rows(person)).containsExactly("EMPLOYEE:" + a.defaultDepartment());
    }

    @Test
    void aForeignOrUnknownPersonAndAForeignDepartmentAre404WithTheSameBody() throws Exception {
        String foreigner = db.member(b.id(), b.defaultDepartment(), Role.EMPLOYEE);
        String person = db.member(a.id(), a.defaultDepartment(), Role.EMPLOYEE);

        var foreign = place(cm(managerA), foreigner, a.defaultDepartment(), "[\"EMPLOYEE\"]");
        var unknown =
                place(
                        cm(managerA),
                        "nobody-" + UUID.randomUUID(),
                        a.defaultDepartment(),
                        "[\"EMPLOYEE\"]");
        assertThat(foreign.getStatus()).isEqualTo(404);
        assertThat(code(foreign)).isEqualTo("MEMBER_NOT_FOUND");
        assertThat(foreign.getContentAsString()).isEqualTo(unknown.getContentAsString());
        assertThat(send(get("/api/v1/memberships/" + foreigner), cm(managerA), null).getStatus())
                .isEqualTo(404);

        var foreignDepartment =
                place(cm(managerA), person, b.defaultDepartment(), "[\"EMPLOYEE\"]");
        var unknownDepartment = place(cm(managerA), person, UUID.randomUUID(), "[\"EMPLOYEE\"]");
        assertThat(foreignDepartment.getStatus()).isEqualTo(404);
        assertThat(code(foreignDepartment)).isEqualTo("DEPARTMENT_NOT_FOUND");
        assertThat(foreignDepartment.getContentAsString())
                .isEqualTo(unknownDepartment.getContentAsString());

        assertThat(db.rows(foreigner)).containsExactly("EMPLOYEE:" + b.defaultDepartment());
        assertThat(db.rows(person)).containsExactly("EMPLOYEE:" + a.defaultDepartment());
    }

    @Test
    void rolesOutsideTheClientManagersAuthorityAndSelfChangesAre403() throws Exception {
        String person = db.member(a.id(), a.defaultDepartment(), Role.EMPLOYEE);
        for (String roles :
                new String[] {
                    "[\"CLIENT_MANAGER\"]",
                    "[\"ADMIN\"]",
                    "[\"FLEET_MANAGER\",\"EMPLOYEE\"]",
                    "[\"TECHNICIAN\"]"
                }) {
            var response = place(cm(managerA), person, a.defaultDepartment(), roles);
            assertThat(response.getStatus()).as(roles).isEqualTo(403);
            assertThat(code(response)).isEqualTo("TARGET_NOT_ALLOWED");
        }
        var self = place(cm(managerA), managerA, a.defaultDepartment(), "[\"EMPLOYEE\"]");
        assertThat(self.getStatus()).isEqualTo(403);
        assertThat(code(self)).isEqualTo("TARGET_NOT_ALLOWED");
        assertThat(db.rows(person)).containsExactly("EMPLOYEE:" + a.defaultDepartment());
        assertThat(db.rows(managerA)).containsExactly("CLIENT_MANAGER:" + a.defaultDepartment());
    }

    @Test
    void aDeactivatedAccountIs409() throws Exception {
        String person = db.member(a.id(), a.defaultDepartment(), Role.EMPLOYEE);
        db.deactivate(person);
        var response = place(cm(managerA), person, db.department(a.id(), "Late"), "[\"EMPLOYEE\"]");
        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(code(response)).isEqualTo("ACCOUNT_DEACTIVATED");
        assertThat(db.rows(person)).containsExactly("EMPLOYEE:" + a.defaultDepartment());
    }

    @Test
    void malformedBodiesAre422() throws Exception {
        String person = db.member(a.id(), a.defaultDepartment(), Role.EMPLOYEE);
        for (String body :
                new String[] {
                    "{\"roles\":[\"EMPLOYEE\"]}",
                    "{\"departmentId\":\"" + a.defaultDepartment() + "\"}",
                    "{\"departmentId\":\""
                            + a.defaultDepartment()
                            + "\",\"roles\":[\"EMPLOYEE\",\"EMPLOYEE\"]}",
                    "{\"departmentId\":\"" + a.defaultDepartment() + "\",\"roles\":[\"OWNER\"]}",
                    "{\"departmentId\":\"not-a-uuid\",\"roles\":[]}",
                    "not json"
                }) {
            var response = send(put("/api/v1/memberships/" + person), cm(managerA), body);
            assertThat(response.getStatus()).as(body).isEqualTo(422);
            assertThat(code(response)).isEqualTo("VALIDATION_FAILED");
        }
        assertThat(db.rows(person)).containsExactly("EMPLOYEE:" + a.defaultDepartment());
    }

    @Test
    void theMemberListShowsOnlyTheCallersOrganizationWithRolesAndDepartment() throws Exception {
        String person = db.member(a.id(), a.defaultDepartment(), Role.EMPLOYEE);
        db.member(b.id(), b.defaultDepartment(), Role.EMPLOYEE);
        var list = send(get("/api/v1/memberships"), cm(managerA), null);
        assertThat(list.getStatus()).isEqualTo(200);
        List<String> subjects = JsonPath.read(list.getContentAsString(), "$[*].subject");
        assertThat(subjects).containsExactlyInAnyOrder(managerA, person);
        List<String> departments = JsonPath.read(list.getContentAsString(), "$[*].departmentName");
        assertThat(departments).containsOnly("General");
    }

    private long departmentsOf(UUID organization) {
        return db.system(() ->
                jdbc.sql("SELECT count(*) FROM department WHERE organization_id = ?")
                        .param(organization)
                        .query(Long.class)
                        .single());
    }
}
