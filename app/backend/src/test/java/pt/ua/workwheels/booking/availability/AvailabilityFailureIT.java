package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;
import pt.ua.workwheels.organization.api.DepartmentQuotaQuery;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

/**
 * C-8 to C-10: when a fact cannot be read the search fails as a whole; it never lists a vehicle,
 * never claims that nothing is free, writes nothing and recovers on the next request. Uses a real
 * server, because only there the error becomes the response the client sees.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    AvailabilityTestConfiguration.class,
    AvailabilityFailureIT.Faults.class
})
class AvailabilityFailureIT {
    private static final Request TOMORROW = Request.at(1_740, 60);

    /** Sits in front of the two real ports; it records the vehicles asked about and can fail. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Faults implements BeanPostProcessor {
        private final List<UUID> asked = new CopyOnWriteArrayList<>();
        private volatile Predicate<Collection<UUID>> telemetryFails = ids -> false;
        private volatile boolean quotaFails;

        void none() {
            asked.clear();
            telemetryFails = ids -> false;
            quotaFails = false;
        }

        @Override
        public Object postProcessAfterInitialization(Object bean, String name) {
            if (bean instanceof LatestTelemetryQuery) {
                return intercepted(
                        bean,
                        LatestTelemetryQuery.class,
                        call -> {
                            if (call.getMethod().getName().equals("findByVehicleIds")) {
                                @SuppressWarnings("unchecked")
                                var ids = (Collection<UUID>) call.getArguments()[0];
                                asked.addAll(ids);
                                failIf(telemetryFails.test(ids));
                            } else if (call.getMethod().getName().equals("findByVehicleId")) {
                                asked.add((UUID) call.getArguments()[0]);
                            }
                            return call.proceed();
                        });
            }
            if (bean instanceof DepartmentQuotaQuery) {
                return intercepted(
                        bean,
                        null,
                        call -> {
                            failIf(quotaFails && call.getMethod().getName().equals("quotaOf"));
                            return call.proceed();
                        });
            }
            return bean;
        }

        private static void failIf(boolean fails) {
            if (fails) {
                throw new IllegalStateException("injected");
            }
        }

        private static Object intercepted(Object bean, Class<?> type, MethodInterceptor advice) {
            ProxyFactory factory = new ProxyFactory();
            factory.setTarget(bean);
            if (type == null) {
                factory.setProxyTargetClass(true);
            } else {
                factory.addInterface(type);
            }
            factory.addAdvice(advice);
            return factory.getProxy();
        }
    }

    @BeforeEach
    @AfterEach
    void working() {
        faults.none();
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestConfiguration.register(registry);
    }

    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired Faults faults;
    @Autowired MeterRegistry meters;
    @LocalServerPort int port;

    private PostgresAvailabilityWorld world(List<Bike> bikes, List<Slot> slots) {
        return new PostgresAvailabilityWorld(
                null, jdbc, tx, new AvailabilityScenario(Rules.DEFAULT, 5, bikes, slots, TOMORROW));
    }

    private HttpResponse<String> search(PostgresAvailabilityWorld world) throws Exception {
        String query =
                "hubId="
                        + world.hubs.get(Place.REQUESTED)
                        + "&type=ELECTRIC_BIKE&durationMinutes=60&start="
                        + URLEncoder.encode("2026-12-15T14:00:00Z", StandardCharsets.UTF_8);
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://localhost:"
                                                    + port
                                                    + "/api/v1/availability?"
                                                    + query))
                            .header("Authorization", "Bearer " + world.token())
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }

    private double failures() {
        return meters.counter("workwheels.availability.searches", "outcome", "error").count();
    }

    private void failsWithoutAnAnswer(PostgresAvailabilityWorld world) throws Exception {
        String before = AvailabilityApiIT.fingerprint(world);
        double failures = failures();
        HttpResponse<String> response = search(world);
        assertThat(failures()).isEqualTo(failures + 1);
        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.body())
                .doesNotContain(
                        "EB-",
                        "vehicles",
                        "NO_VEHICLE_AVAILABLE",
                        "QUOTA_EXCEEDED",
                        "injected",
                        "Exception",
                        "at pt.ua");
        assertThat(AvailabilityApiIT.fingerprint(world)).isEqualTo(before);
    }

    @Test
    void telemetryFailingForOneVehicleOrForAllFailsTheSearchUntilItRecovers() throws Exception {
        var world =
                world(
                        List.of(Bike.at(Place.REQUESTED, "EB-1"), Bike.at(Place.REQUESTED, "EB-2")),
                        List.of());
        assertThat(search(world).statusCode()).isEqualTo(200);

        UUID second = world.bikes.get(1);
        faults.telemetryFails = ids -> ids.contains(second);
        failsWithoutAnAnswer(world);

        faults.telemetryFails = ids -> true;
        failsWithoutAnAnswer(world);

        faults.none();
        HttpResponse<String> recovered = search(world);
        assertThat(recovered.statusCode()).isEqualTo(200);
        assertThat(recovered.body()).contains("EB-1", "EB-2");
    }

    @Test
    void anUnreadableQuotaIsNotTreatedAsFullNorAsFree() throws Exception {
        var world = world(List.of(Bike.at(Place.REQUESTED, "EB-1")), List.of());
        faults.quotaFails = true;
        failsWithoutAnAnswer(world);
        faults.none();
        assertThat(search(world).body()).contains("EB-1");
    }

    @Test
    void anOrganizationWithoutRulesDoesNotAllowEverything() throws Exception {
        var world = world(List.of(Bike.at(Place.REQUESTED, "EB-1")), List.of());
        world.sql("DELETE FROM use_rules WHERE organization_id = ?", world.own.id());
        failsWithoutAnAnswer(world);
    }

    /** I-5: telemetry opens its own system scope, so only ids read in the caller's scope go in. */
    @Test
    void telemetryIsAskedOnlyAboutTheCallersVehicles() throws Exception {
        var world =
                world(
                        List.of(
                                Bike.at(Place.REQUESTED, "EB-1"),
                                Bike.at(Place.REQUESTED, "EB-2"),
                                Bike.at(Place.NEAR, "EB-3"),
                                Bike.at(Place.FOREIGN, "NV-1"),
                                Bike.at(Place.UNALLOCATED, "EB-4")),
                        List.of());
        faults.none();
        assertThat(search(world).statusCode()).isEqualTo(200);
        assertThat(faults.asked).containsOnly(world.bikes.get(0), world.bikes.get(1));
    }
}
