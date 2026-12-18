package pt.ua.workwheels.booking.availability;

import java.time.Instant;
import java.util.List;

/**
 * One complete, readable database state plus one request, in whole minutes after {@link #NOW}. It
 * contains plain numbers only, no production type, so that {@link AvailabilityOracle} can derive
 * the expected answer without calling the code under test.
 *
 * @param quota configured department quota of the caller
 */
public record AvailabilityScenario(
        Rules rules, int quota, List<Bike> bikes, List<Slot> slots, Request request) {
    /** The fixed "now" of every scenario (the instant of the WW-29 test design). */
    public static final Instant NOW = Instant.parse("2026-12-14T09:00:00Z");

    public static final int HORIZON_MINUTES = 30 * 24 * 60;

    public record Rules(int maxDuration, int minBattery, int turnaround) {
        public static final Rules DEFAULT = new Rules(120, 20, 10);
    }

    /** Where a bike stands. Distances are from {@link #REQUESTED}. */
    public enum Place {
        REQUESTED,
        /** Same organization, about 850 m away. */
        NEAR,
        /** Same organization, about 3 km away. */
        FAR,
        /** Allocated to the caller's organization, moving to the requested hub, at no hub. */
        TRANSIT,
        /** Another organization, about 100 m away: nearer than every own hub. */
        FOREIGN,
        /** Allocated to no organization. */
        UNALLOCATED;

        public boolean own() {
            return this != FOREIGN && this != UNALLOCATED;
        }
    }

    /** Last reading: battery and the age in seconds by each of the two clocks (BR5). */
    public record Reading(int battery, int observedAge, int receivedAge) {
        public static Reading of(int battery, int age) {
            return new Reading(battery, age, age);
        }
    }

    /**
     * @param reading null when the vehicle never reported
     */
    public record Bike(
            String name, Place place, String type, String state, boolean active, Reading reading) {
        public static Bike at(Place place, String name) {
            return new Bike(name, place, "ELECTRIC_BIKE", "AVAILABLE", true, Reading.of(80, 5));
        }

        public Bike withState(String value) {
            return new Bike(name, place, type, value, active, reading);
        }

        public Bike withType(String value) {
            return new Bike(name, place, value, state, active, reading);
        }

        public Bike withReading(Reading value) {
            return new Bike(name, place, type, state, active, value);
        }

        public Bike inactive() {
            return new Bike(name, place, type, state, false, reading);
        }
    }

    /**
     * A stored booking.
     *
     * @param bike index in {@link #bikes}
     * @param ownDepartment whether it belongs to the caller's department (always false in effect
     *     for a bike of another organization)
     * @param turnaround the buffer frozen when the booking was accepted (XD-09)
     * @param bookedFrom the hub the booking was made at; it can differ from where the bike is now
     */
    public record Slot(
            int bike,
            boolean ownDepartment,
            String status,
            int start,
            int end,
            int turnaround,
            Place bookedFrom) {
        public static Slot confirmed(int bike, boolean ownDepartment, int start, int end) {
            return new Slot(bike, ownDepartment, "CONFIRMED", start, end, 10, Place.REQUESTED);
        }

        public Slot withStatus(String value) {
            return new Slot(bike, ownDepartment, value, start, end, turnaround, bookedFrom);
        }

        public Slot withTurnaround(int value) {
            return new Slot(bike, ownDepartment, status, start, end, value, bookedFrom);
        }

        public Slot from(Place value) {
            return new Slot(bike, ownDepartment, status, start, end, turnaround, value);
        }

        public boolean blocks() {
            return status.equals("CONFIRMED") || status.equals("STARTED");
        }

        public int blockedUntil() {
            return end + turnaround;
        }
    }

    /**
     * @param now the literal token {@code now} (RQ-22); then {@code start} is 0
     *     <p>An explicit start at this very instant is immediate too (PO decision of 2026-12-16).
     */
    public record Request(boolean now, int start, int duration) {
        public static Request now(int duration) {
            return new Request(true, 0, duration);
        }

        public boolean immediate() {
            return now || start == 0;
        }

        public static Request at(int start, int duration) {
            return new Request(false, start, duration);
        }
    }

    public AvailabilityScenario with(Request other) {
        return new AvailabilityScenario(rules, quota, bikes, slots, other);
    }

    public AvailabilityScenario withSlots(List<Slot> other) {
        return new AvailabilityScenario(rules, quota, bikes, other, request);
    }

    public AvailabilityScenario withBikes(List<Bike> other) {
        return new AvailabilityScenario(rules, quota, other, slots, request);
    }

    public AvailabilityScenario withQuota(int other) {
        return new AvailabilityScenario(rules, other, bikes, slots, request);
    }

    public AvailabilityScenario withRules(Rules other) {
        return new AvailabilityScenario(other, quota, bikes, slots, request);
    }
}
