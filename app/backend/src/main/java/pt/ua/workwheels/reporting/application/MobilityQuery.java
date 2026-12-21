package pt.ua.workwheels.reporting.application;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.billing.api.TripCharges;
import pt.ua.workwheels.booking.api.MyBookings;
import pt.ua.workwheels.booking.api.TripFacts;
import pt.ua.workwheels.booking.api.TripHistoryPage;
import pt.ua.workwheels.booking.api.TripReads;
import pt.ua.workwheels.booking.api.TripView;
import pt.ua.workwheels.organization.api.DepartmentQuery;
import pt.ua.workwheels.organization.api.DepartmentRef;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.reporting.domain.ChargeLine;
import pt.ua.workwheels.reporting.domain.HistoryPosition;

/**
 * WW-89 "My mobility": the employee's active trip, upcoming bookings and finished trips with what
 * each cost the department. Read-only; only public module APIs. The subject and organization come
 * from the session (iam), never from a request parameter.
 */
@Service
public class MobilityQuery {
    public static final int UPCOMING = 10;
    public static final int PAGE = 20;

    private final TripReads trips;
    private final MyBookings bookings;
    private final TripCharges charges;
    private final Hubs hubs;
    private final DepartmentQuery departments;
    private final MobilityCursors cursors;

    public MobilityQuery(
            TripReads trips,
            MyBookings bookings,
            TripCharges charges,
            Hubs hubs,
            DepartmentQuery departments,
            MobilityCursors cursors) {
        this.trips = trips;
        this.bookings = bookings;
        this.charges = charges;
        this.hubs = hubs;
        this.departments = departments;
        this.cursors = cursors;
    }

    public record ActiveTrip(
            UUID id,
            String status,
            String vehicleIdentifier,
            UUID startHubId,
            String startHubName,
            Instant actualStart,
            Instant plannedEnd,
            Instant returnBy,
            TripView.Warning latestWarning) {}

    public record Upcoming(
            UUID id, UUID hubId, String hubName, String vehicleType, Instant start, Instant end) {}

    /**
     * @param endHubName null when the operator closed the trip ({@code RECOVERED})
     * @param charges empty means "No charge"
     */
    public record TripLine(
            UUID id,
            String status,
            String startHubName,
            String endHubName,
            Instant actualStart,
            Instant actualEnd,
            List<ChargeLine> charges) {}

    public record History(List<TripLine> items, String nextCursor) {}

    public record Mobility(ActiveTrip activeTrip, List<Upcoming> upcoming, History history) {}

    @Transactional(readOnly = true)
    public Mobility mobility(String subject, UUID organizationId) {
        Map<UUID, String> hubNames = hubNames(organizationId);
        ActiveTrip active =
                trips.activeTripViewOf(subject).map(view -> active(view, hubNames)).orElse(null);
        List<Upcoming> upcoming =
                bookings.upcoming(subject, UPCOMING).stream()
                        .map(b ->
                                new Upcoming(
                                        b.id(),
                                        b.hubId(),
                                        hubNames.get(b.hubId()),
                                        b.vehicleType(),
                                        b.start(),
                                        b.end()))
                        .toList();
        return new Mobility(active, upcoming, page(subject, organizationId, null, hubNames));
    }

    @Transactional(readOnly = true)
    public History history(String subject, UUID organizationId, String cursor) {
        HistoryPosition after = cursors.read(cursor, subject, organizationId);
        return page(subject, organizationId, after, hubNames(organizationId));
    }

    private History page(
            String subject,
            UUID organizationId,
            HistoryPosition after,
            Map<UUID, String> hubNames) {
        TripHistoryPage page =
                trips.completedHistoryOf(
                        subject,
                        after == null ? null : after.actualStart(),
                        after == null ? null : after.tripId(),
                        PAGE);
        List<TripFacts> items = page.items();
        Map<UUID, TripCharges.Summary> charged =
                charges.summaryOf(items.stream().map(TripFacts::id).toList());
        Map<UUID, String> departmentNames = departmentNames(organizationId, items);
        List<TripLine> lines =
                items.stream()
                        .map(t -> line(t, charged.get(t.id()), hubNames, departmentNames))
                        .toList();
        String next = null;
        if (page.hasMore() && !items.isEmpty()) {
            TripFacts last = items.get(items.size() - 1);
            next =
                    cursors.issue(
                            new HistoryPosition(last.actualStart(), last.id()),
                            subject,
                            organizationId);
        }
        return new History(lines, next);
    }

    private static ActiveTrip active(TripView view, Map<UUID, String> hubNames) {
        List<TripView.Warning> warnings = view.warnings();
        return new ActiveTrip(
                view.id(),
                view.status(),
                view.vehicleIdentifier(),
                view.startHubId(),
                hubNames.get(view.startHubId()),
                view.actualStart(),
                view.plannedEnd(),
                view.returnBy(),
                warnings.isEmpty() ? null : warnings.get(warnings.size() - 1));
    }

    private static TripLine line(
            TripFacts trip,
            TripCharges.Summary summary,
            Map<UUID, String> hubNames,
            Map<UUID, String> departmentNames) {
        String department = departmentNames.get(trip.departmentId());
        List<ChargeLine> lines =
                summary == null
                        ? List.of()
                        : ChargeLine.of(
                                summary.overtimeCents(),
                                summary.overtime() == null ? null : summary.overtime().name(),
                                summary.depositCaptureCents(),
                                summary.capture() == TripCharges.CaptureState.KEPT,
                                summary.currency(),
                                department);
        return new TripLine(
                trip.id(),
                trip.status(),
                hubNames.get(trip.startHubId()),
                trip.endHubId() == null ? null : hubNames.get(trip.endHubId()),
                trip.actualStart(),
                trip.actualEnd(),
                lines);
    }

    private Map<UUID, String> hubNames(UUID organizationId) {
        Map<UUID, String> names = new HashMap<>();
        for (HubView hub : hubs.list(organizationId)) names.put(hub.id(), hub.name());
        return names;
    }

    /** The department of each trip's booking (BR19), read once per page. */
    private Map<UUID, String> departmentNames(UUID organizationId, List<TripFacts> items) {
        Map<UUID, String> names = new HashMap<>();
        if (items.isEmpty()) return names;
        for (DepartmentRef d : departments.departmentsOf(organizationId))
            names.put(d.id(), d.name());
        return names;
    }
}
