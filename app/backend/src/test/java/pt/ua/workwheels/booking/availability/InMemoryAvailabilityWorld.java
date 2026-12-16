package pt.ua.workwheels.booking.availability;

import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import pt.ua.workwheels.booking.application.AvailabilityService;
import pt.ua.workwheels.booking.application.BookingRefusalException;
import pt.ua.workwheels.booking.application.CreateBooking;
import pt.ua.workwheels.booking.application.SearchAvailability;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Hub;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Listed;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.CancelReason;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.AccountGuard;
import pt.ua.workwheels.organization.api.DepartmentQuota;
import pt.ua.workwheels.organization.api.DepartmentQuotaQuery;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.UseRules;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.organization.api.VehicleTypeCatalogue;
import pt.ua.workwheels.support.MutableClock;
import pt.ua.workwheels.telemetry.api.FreshnessPolicy;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

/**
 * The real {@link SearchAvailability}, {@link AvailabilityService} and {@link CreateBooking} over
 * in-memory ports. Only the ports are doubles, and they hold facts, not rules. The services are
 * wired by type, so a new constructor parameter of a shared service does not break the tests.
 */
public class InMemoryAvailabilityWorld implements AvailabilityWorld {
    static final UUID OWN_ORGANIZATION = UUID.randomUUID();
    static final UUID FOREIGN_ORGANIZATION = UUID.randomUUID();
    static final UUID OWN_DEPARTMENT = UUID.randomUUID();
    static final UUID OTHER_DEPARTMENT = UUID.randomUUID();
    static final double LATITUDE = 40.63;

    /** Degrees of latitude north of the requested hub: about 850 m, 3 km and 100 m. */
    static final Map<Place, Double> OFFSETS =
            Map.of(
                    Place.REQUESTED,
                    0.0,
                    Place.NEAR,
                    0.00764,
                    Place.FAR,
                    0.027,
                    Place.FOREIGN,
                    0.0009);

    final Map<Place, UUID> hubIds = new EnumMap<>(Place.class);
    final List<HubView> hubs = new ArrayList<>();
    final List<CandidateVehicle> vehicles = new ArrayList<>();
    final Map<UUID, LatestTelemetry> telemetry = new LinkedHashMap<>();
    final InMemoryBookings bookings = new InMemoryBookings(this::vehicle);
    final CountingTransactions transactions = new CountingTransactions();
    final MutableClock clock = new MutableClock();

    /** Time for the alternatives budget: it only moves when a test moves it. */
    final MockClock stopwatch = new MockClock();

    final SimpleMeterRegistry meters = new SimpleMeterRegistry(SimpleConfig.DEFAULT, stopwatch);
    final AvailabilityScenario scenario;
    int telemetryReads;
    Runnable onFleetRead = () -> {};
    Optional<UUID> department = Optional.of(OWN_DEPARTMENT);
    Function<UUID, Optional<UseRules>> rules;
    Function<UUID, Optional<DepartmentQuota>> quota;

    private final SearchAvailability search;
    private final CreateBooking create;

    public InMemoryAvailabilityWorld(AvailabilityScenario scenario) {
        this.scenario = scenario;
        clock.set(AvailabilityScenario.NOW);
        OFFSETS.forEach((place, offset) -> hubIds.put(place, hub(place, offset)));
        scenario.bikes().forEach(this::add);
        scenario.slots().forEach(this::add);
        rules = organization -> Optional.of(rulesOf(scenario.rules()));
        quota = department -> Optional.of(quotaOf(department));

        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        beans.registerSingleton("store", bookings);
        beans.registerSingleton("clock", clock);
        beans.registerSingleton("meters", meters);
        beans.registerSingleton("transactions", transactions);
        beans.registerSingleton("freshness", new FreshnessPolicy(Duration.ofSeconds(50)));
        beans.registerSingleton("types", catalogue());
        beans.registerSingleton("guard", (AccountGuard) subject -> {});
        beans.registerSingleton("memberships", memberships());
        beans.registerSingleton("useRules", useRules());
        beans.registerSingleton("quotaQuery", quotaQuery());
        beans.registerSingleton("hubs", hubs());
        beans.registerSingleton("hubVehicles", hubVehicles());
        beans.registerSingleton("telemetry", telemetryQuery());
        beans.registerSingleton("service", wire(beans, AvailabilityService.class));
        search = transactional(wire(beans, SearchAvailability.class));
        create = transactional(wire(beans, CreateBooking.class));
    }

    @Override
    public SearchAnswer search(Request request) {
        SearchAvailability.Result result =
                search(
                        hubIds.get(Place.REQUESTED).toString(),
                        "ELECTRIC_BIKE",
                        startOf(request),
                        String.valueOf(request.duration()));
        if ((result.reason() == null) != (result.alternatives() == null)) {
            throw new AssertionError("alternatives come with a reason, and only then: " + result);
        }
        return new SearchAnswer(
                result.reason(),
                result.vehicles().stream()
                        .map(v -> {
                            if (v.batteryUnknown() != (v.batteryPercent() == null)) {
                                throw new AssertionError("contradictory battery view: " + v);
                            }
                            return new Listed(v.identifier(), v.batteryPercent());
                        })
                        .toList(),
                next(result.alternatives()),
                others(result.alternatives()));
    }

    SearchAvailability.Result search(String hubId, String type, String start, String duration) {
        return search.search(
                new SearchAvailability.Command(
                        "marta", OWN_ORGANIZATION, hubId, type, start, duration));
    }

    @Override
    public BookingAnswer book(Request request) {
        try {
            Booking booking =
                    create.create(
                                    new CreateBooking.Command(
                                            "marta",
                                            OWN_ORGANIZATION,
                                            hubIds.get(Place.REQUESTED),
                                            "ELECTRIC_BIKE",
                                            startOf(request),
                                            request.duration(),
                                            null,
                                            null))
                            .booking();
            return new BookingAnswer(true, booking.vehicleIdentifier(), null, null, List.of());
        } catch (BookingRefusalException refused) {
            return new BookingAnswer(
                    false,
                    null,
                    refused.code().name(),
                    next(refused.alternatives()),
                    others(refused.alternatives()));
        }
    }

    static String startOf(Request request) {
        return request.now() ? "now" : at(request.start()).toString();
    }

    static Instant at(int minute) {
        return AvailabilityScenario.NOW.plus(Duration.ofMinutes(minute));
    }

    static int minute(Instant instant) {
        Duration since = Duration.between(AvailabilityScenario.NOW, instant);
        if (!since.equals(Duration.ofMinutes(since.toMinutes()))) {
            throw new AssertionError("not a whole minute: " + instant);
        }
        return Math.toIntExact(since.toMinutes());
    }

    private static NextStart next(AvailabilityService.Alternatives alternatives) {
        if (alternatives == null || alternatives.nextFreeStart() == null) {
            return null;
        }
        var next = alternatives.nextFreeStart();
        return new NextStart(minute(next.start()), minute(next.end()), next.vehicleCount());
    }

    private List<Hub> others(AvailabilityService.Alternatives alternatives) {
        return alternatives == null
                ? List.of()
                : alternatives.otherHubs().stream()
                        .map(o -> new Hub(placeOf(o.hubId()), o.vehicleCount()))
                        .toList();
    }

    private Place placeOf(UUID hubId) {
        return hubIds.entrySet().stream()
                .filter(e -> e.getValue().equals(hubId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("unknown hub " + hubId))
                .getKey();
    }

    // ---- facts -------------------------------------------------------------------------------

    private UUID hub(Place place, double offset) {
        return hub(
                place.name(),
                LATITUDE + offset,
                place.own() ? OWN_ORGANIZATION : FOREIGN_ORGANIZATION);
    }

    UUID hub(String name, double latitude, UUID organization) {
        return hub(UUID.randomUUID(), name, latitude, organization);
    }

    UUID hub(UUID id, String name, Double latitude, UUID organization) {
        return hub(id, name, latitude, -8.65, organization);
    }

    UUID hub(UUID id, String name, Double latitude, double longitude, UUID organization) {
        hubs.add(
                new HubView(
                        id,
                        organization,
                        name,
                        latitude == null ? null : BigDecimal.valueOf(latitude),
                        BigDecimal.valueOf(longitude),
                        50,
                        0));
        return id;
    }

    private void add(Bike bike) {
        boolean moving = bike.place() == Place.TRANSIT;
        add(
                bike,
                bike.place() == Place.UNALLOCATED
                        ? null
                        : bike.place().own() ? OWN_ORGANIZATION : FOREIGN_ORGANIZATION,
                hubIds.get(bike.place()),
                moving);
    }

    UUID add(Bike bike, UUID organization, UUID hub, boolean relocating) {
        UUID id = UUID.randomUUID();
        vehicles.add(
                new CandidateVehicle(
                        id,
                        bike.name(),
                        bike.type(),
                        bike.state(),
                        bike.active(),
                        organization,
                        hub,
                        relocating,
                        0L));
        if (bike.reading() != null) {
            telemetry.put(
                    id,
                    new LatestTelemetry(
                            id,
                            bike.reading().battery(),
                            false,
                            "any",
                            false,
                            List.of(),
                            AvailabilityScenario.NOW.minusSeconds(bike.reading().observedAge()),
                            AvailabilityScenario.NOW.minusSeconds(bike.reading().receivedAge())));
        }
        return id;
    }

    private void add(Slot slot) {
        CandidateVehicle vehicle = vehicles.get(slot.bike());
        boolean foreign = !scenario.bikes().get(slot.bike()).place().own();
        BookingStatus status = BookingStatus.valueOf(slot.status());
        Instant end = at(slot.end());
        bookings.rows.add(
                new Booking(
                        UUID.randomUUID(),
                        foreign ? FOREIGN_ORGANIZATION : OWN_ORGANIZATION,
                        foreign
                                ? UUID.randomUUID()
                                : slot.ownDepartment() ? OWN_DEPARTMENT : OTHER_DEPARTMENT,
                        "someone",
                        hubIds.get(foreign ? Place.FOREIGN : slot.bookedFrom()),
                        null,
                        vehicle.id(),
                        vehicle.identifier(),
                        vehicle.type(),
                        status,
                        status == BookingStatus.CANCELLED ? CancelReason.USER : null,
                        at(slot.start()),
                        end,
                        end,
                        at(slot.blockedUntil()),
                        at(slot.start()).plusSeconds(1),
                        0,
                        120,
                        20,
                        15,
                        0,
                        "EUR",
                        null,
                        null,
                        AvailabilityScenario.NOW,
                        status == BookingStatus.CONFIRMED ? null : AvailabilityScenario.NOW,
                        0));
    }

    private CandidateVehicle vehicle(UUID id) {
        return vehicles.stream().filter(v -> v.id().equals(id)).findFirst().orElseThrow();
    }

    static UseRules rulesOf(AvailabilityScenario.Rules rules) {
        return new UseRules(
                OWN_ORGANIZATION,
                0,
                Duration.ofMinutes(rules.maxDuration()),
                rules.minBattery(),
                Duration.ofMinutes(rules.turnaround()),
                Duration.ofMinutes(15),
                0,
                "EUR");
    }

    private DepartmentQuota quotaOf(UUID department) {
        int allocated =
                (int)
                        vehicles.stream()
                                .filter(v -> OWN_ORGANIZATION.equals(v.organizationId()))
                                .count();
        return new DepartmentQuota(
                department,
                OWN_ORGANIZATION,
                scenario.quota(),
                allocated,
                Math.min(scenario.quota(), allocated));
    }

    // ---- ports -------------------------------------------------------------------------------

    private static VehicleTypeCatalogue catalogue() {
        return () -> Set.of("ELECTRIC_BIKE", "CARGO_BIKE");
    }

    private MembershipService memberships() {
        return port(
                MembershipService.class,
                Map.of(
                        "bookingDepartmentOf",
                        args -> "marta".equals(args[0]) ? department : Optional.empty()));
    }

    private UseRulesApi useRules() {
        return port(
                UseRulesApi.class,
                Map.of(
                        "rulesFor", args -> rules.apply((UUID) args[0]),
                        "lockQuota", args -> quota.apply((UUID) args[0]).orElseThrow()));
    }

    private DepartmentQuotaQuery quotaQuery() {
        return port(
                DepartmentQuotaQuery.class, Map.of("quotaOf", args -> quota.apply((UUID) args[0])));
    }

    /** Tenant scoped like the real port: a foreign hub is indistinguishable from an unknown one. */
    private Hubs hubs() {
        return port(
                Hubs.class,
                Map.of(
                        "find",
                        args ->
                                hubs.stream()
                                        .filter(h -> h.organizationId().equals(OWN_ORGANIZATION))
                                        .filter(h -> h.id().equals(args[0]))
                                        .findFirst(),
                        "list",
                        args ->
                                hubs.stream()
                                        .filter(h -> h.organizationId().equals(args[0]))
                                        .toList()));
    }

    private HubVehicles hubVehicles() {
        Function<Object[], Object> ofType =
                args -> {
                    onFleetRead.run();
                    return vehicles.stream()
                            .filter(v -> OWN_ORGANIZATION.equals(v.organizationId()))
                            .filter(v -> v.type().equals(args[1]))
                            .toList();
                };
        return port(HubVehicles.class, Map.of("candidates", ofType, "lockByIds", ofType));
    }

    private LatestTelemetryQuery telemetryQuery() {
        return new LatestTelemetryQuery() {
            @Override
            public Optional<LatestTelemetry> findByVehicleId(UUID vehicleId) {
                telemetryReads++;
                return Optional.ofNullable(telemetry.get(vehicleId));
            }
        };
    }

    /** A port with only the named operations; any other call fails the test. */
    private static <T> T port(Class<T> type, Map<String, Function<Object[], Object>> operations) {
        InvocationHandler handler =
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> type.getSimpleName();
                        };
                    }
                    var operation = operations.get(method.getName());
                    if (operation == null) {
                        throw new AssertionError("unexpected call: " + method);
                    }
                    return operation.apply(args);
                };
        return type.cast(
                Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    @SuppressWarnings("unchecked")
    private static <T> T wire(DefaultListableBeanFactory beans, Class<T> type) {
        return (T) beans.autowire(type, AutowireCapableBeanFactory.AUTOWIRE_CONSTRUCTOR, false);
    }

    /** Applies {@code @Transactional} as Spring would. */
    @SuppressWarnings("unchecked")
    private <T> T transactional(T target) {
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(
                new TransactionInterceptor(
                        transactions, new AnnotationTransactionAttributeSource()));
        return (T) factory.getProxy();
    }
}
