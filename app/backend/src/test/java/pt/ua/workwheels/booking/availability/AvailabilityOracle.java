package pt.ua.workwheels.booking.availability;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;

/**
 * The expected answer, derived from the business rules and nothing else. It imports no production
 * class and uses a different method on purpose: it walks every minute instead of comparing interval
 * bounds, so a wrong comparison in {@code BookingInterval} or {@code QuotaPolicy} cannot be
 * repeated here. Sources: BR1, BR2, BR4, BR5, BR17, BR20, BR22, BR26 and the PO decisions on PR
 * #122.
 */
public final class AvailabilityOracle {
    /** BR5 with the approved configuration: five publish intervals of ten seconds, inclusive. */
    private static final int STALE_AFTER_SECONDS = 50;

    private AvailabilityOracle() {}

    /**
     * @param battery null when unknown
     */
    private static final long NEVER_BOOKED = Long.MAX_VALUE;

    public record Listed(String name, Integer battery) {}

    public record Hub(Place place, int bikes) {}

    /** {@code reason} is null when at least one bike is listed. */
    public record Answer(String reason, List<Listed> bikes) {}

    public static Answer search(AvailabilityScenario s) {
        if (!quotaAllows(s, s.request().start(), s.request().duration())) {
            return new Answer("QUOTA_EXCEEDED", List.of());
        }
        List<Listed> listed = bookable(s, Place.REQUESTED, s.request());
        return new Answer(listed.isEmpty() ? "NO_VEHICLE_AVAILABLE" : null, listed);
    }

    /** BR2: the department never uses more vehicles at one instant than its effective quota. */
    static boolean quotaAllows(AvailabilityScenario s, int start, int duration) {
        long fleet = s.bikes().stream().filter(b -> b.place().own()).count();
        long effective = Math.min(s.quota(), fleet);
        return IntStream.range(start, start + duration)
                .allMatch(minute -> 1 + inUseByDepartment(s, minute) <= effective);
    }

    private static long inUseByDepartment(AvailabilityScenario s, int minute) {
        return s.slots().stream()
                .filter(slot -> slot.ownDepartment() && s.bikes().get(slot.bike()).place().own())
                .filter(Slot::blocks)
                .filter(slot -> slot.start() <= minute && minute < slot.end())
                .count();
    }

    /**
     * The bookable bikes of one hub in the order the booking prefers them: BR20 as the Product
     * Owner decided it on 2026-12-16 (specs/WW-30-booking/decisions). Time since the previous
     * booking ended comes first, until one bookable bike has rested 60 minutes: from then on the
     * charge comes first for all of them. A bike never booked before has the longest rest, but does
     * not by itself change the order.
     */
    static List<Listed> bookable(AvailabilityScenario s, Place hub, Request request) {
        record Ranked(Bike bike, long rest, Integer battery) {}
        List<Ranked> ranked = new ArrayList<>();
        for (int i = 0; i < s.bikes().size(); i++) {
            Bike bike = s.bikes().get(i);
            if (bike.place() == hub
                    && bike.active()
                    && bike.type().equals("ELECTRIC_BIKE")
                    && List.of("AVAILABLE", "RESERVED").contains(bike.state())
                    && (!request.now() || chargedEnough(bike, s.rules().minBattery()))
                    && free(s, i, request.start(), request.duration())) {
                ranked.add(new Ranked(bike, rest(s, i, request.start()), knownBattery(bike)));
            }
        }
        boolean rested = ranked.stream().anyMatch(r -> r.rest() >= 60 && r.rest() != NEVER_BOOKED);
        ranked.sort((a, b) -> {
            int byRest = Long.compare(b.rest(), a.rest());
            int byCharge = Integer.compare(charge(b.battery()), charge(a.battery()));
            int first = rested ? byCharge : byRest;
            int second = rested ? byRest : byCharge;
            return first != 0
                    ? first
                    : second != 0 ? second : a.bike().name().compareTo(b.bike().name());
        });
        return ranked.stream().map(r -> new Listed(r.bike().name(), r.battery())).toList();
    }

    /** BR1 and BR22: no minute of use or of turnaround is shared with another booking. */
    private static boolean free(AvailabilityScenario s, int bike, int start, int duration) {
        int until = start + duration + s.rules().turnaround();
        return s.slots().stream()
                .filter(slot -> slot.bike() == bike && slot.blocks())
                .noneMatch(slot ->
                        IntStream.range(start, until)
                                .anyMatch(minute ->
                                        slot.start() <= minute && minute < slot.blockedUntil()));
    }

    private static int charge(Integer battery) {
        return battery == null ? -1 : battery;
    }

    /** Minutes from the end of use (not of the turnaround) of the latest earlier booking. */
    private static long rest(AvailabilityScenario s, int bike, int start) {
        return s.slots().stream()
                .filter(slot -> slot.bike() == bike && slot.blocks())
                .filter(slot -> slot.blockedUntil() <= start)
                .mapToLong(slot -> (long) start - slot.end())
                .min()
                .orElse(NEVER_BOOKED);
    }

    private static boolean chargedEnough(Bike bike, int minimum) {
        Integer battery = knownBattery(bike);
        return battery != null && battery >= minimum;
    }

    /** BR5: the worse of the two clocks decides, and exactly at the limit is still fresh. */
    private static Integer knownBattery(Bike bike) {
        return bike.reading() == null
                        || bike.reading().observedAge() > STALE_AFTER_SECONDS
                        || bike.reading().receivedAge() > STALE_AFTER_SECONDS
                ? null
                : Integer.valueOf(bike.reading().battery());
    }

    /**
     * The first later minute at which quota and a bike allow the same duration, found by trying
     * every minute; null when there is none within the horizon (BR26). After the last booking
     * nothing can change any more, so the walk stops there.
     */
    public static Integer nextFreeStart(AvailabilityScenario s) {
        int last = s.slots().stream().mapToInt(Slot::blockedUntil).max().orElse(0) + 1;
        int limit = Math.min(last, AvailabilityScenario.HORIZON_MINUTES);
        for (int start = s.request().start() + 1; start <= limit; start++) {
            if (startable(s, start)) {
                return start;
            }
        }
        return null;
    }

    /** Whether a later start at the requested hub would be accepted (no battery rule: BR4). */
    public static boolean startable(AvailabilityScenario s, int start) {
        return quotaAllows(s, start, s.request().duration()) && !laterStart(s, start).isEmpty();
    }

    public static List<Listed> laterStart(AvailabilityScenario s, int start) {
        return bookable(s, Place.REQUESTED, Request.at(start, s.request().duration()));
    }

    /**
     * Own hubs with a bike for the requested period, nearest first; none when quota is the cause.
     */
    public static List<Hub> otherHubs(AvailabilityScenario s) {
        if ("QUOTA_EXCEEDED".equals(search(s).reason())) {
            return List.of();
        }
        return List.of(Place.NEAR, Place.FAR).stream()
                .map(place -> new Hub(place, bookable(s, place, s.request()).size()))
                .filter(hub -> hub.bikes() > 0)
                .toList();
    }
}
