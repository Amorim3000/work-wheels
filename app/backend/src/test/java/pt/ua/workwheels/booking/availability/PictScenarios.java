package pt.ua.workwheels.booking.availability;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Reading;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;

/**
 * Turns the generated PICT rows into concrete database states. The models and their reasoning are
 * in {@code specs/WW-29-availability-search/test-design/pict}. Every name becomes real minutes,
 * seconds and rows; nothing here decides whether a vehicle is bookable.
 */
final class PictScenarios {
    static final String VALID = "/availability/availability-valid-3way.tsv";
    static final String SINGLE_FAULT = "/availability/availability-single-fault-2way.tsv";

    /** The buffer every stored booking was accepted with. */
    private static final int FROZEN = 10;

    /** Bikes of a type nobody searches; they carry the bookings that only count for the quota. */
    private static final int QUOTA_BIKE = 1;

    private static final int SECOND_QUOTA_BIKE = 2;

    private PictScenarios() {}

    record Row(int line, Map<String, String> values) {
        private String get(String name) {
            return values.getOrDefault(name, "None");
        }

        boolean quotaFault() {
            return get("Fault").startsWith("QuotaFull");
        }

        boolean healthyHere() {
            return get("Healthy").equals("SameHub");
        }

        @Override
        public String toString() {
            return "row " + line + " " + values.values();
        }
    }

    static List<Row> rows(String resource) {
        try (InputStream in = PictScenarios.class.getResourceAsStream(resource)) {
            List<String> lines =
                    new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
            String[] names = lines.getFirst().split("\t");
            List<Row> rows = new ArrayList<>();
            for (int i = 1; i < lines.size(); i++) {
                String[] cells = lines.get(i).split("\t");
                Map<String, String> values = new LinkedHashMap<>();
                for (int c = 0; c < names.length; c++) {
                    values.put(names[c], cells[c]);
                }
                rows.add(new Row(i, values));
            }
            return rows;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static AvailabilityScenario scenario(Row row) {
        boolean now = row.get("Start").equals("Now");
        int start =
                switch (row.get("Start")) {
                    case "Now", "ThisInstant" -> 0;
                    case "InFiveMinutes" -> 5;
                    case "Future" -> 300;
                    default -> throw unknown(row, "Start");
                };
        int duration = Integer.parseInt(row.get("Duration"));
        int end = start + duration;
        Rules rules =
                new Rules(
                        120,
                        20,
                        switch (row.get("Buffers")) {
                            case "Unchanged" -> FROZEN;
                            case "RuleRaisedLater" -> 15;
                            case "RuleLoweredLater" -> 5;
                            default -> throw unknown(row, "Buffers");
                        });

        List<Bike> bikes = new ArrayList<>();
        bikes.add(subject(row));
        bikes.add(Bike.at(Place.FAR, "CB-1").withType("CARGO_BIKE"));
        bikes.add(Bike.at(Place.FAR, "CB-2").withType("CARGO_BIKE"));
        List<Slot> slots = new ArrayList<>();
        previous(row, start, end, slots);
        next(row, start, end, rules, slots);
        rival(row, start, end, bikes, slots);
        int quota = quota(row, start, end, slots);
        return new AvailabilityScenario(
                rules, quota, bikes, slots, new Request(now, start, duration));
    }

    private static Bike subject(Row row) {
        String fault = row.get("Fault");
        Place place =
                switch (fault) {
                    case "OtherHub" -> Place.NEAR;
                    case "OtherOrganization" -> Place.FOREIGN;
                    case "Unallocated" -> Place.UNALLOCATED;
                    case "Relocating" -> Place.TRANSIT;
                    default -> Place.REQUESTED;
                };
        String state =
                switch (fault) {
                    case "InMaintenance" -> "MAINTENANCE";
                    case "Retired" -> "RETIRED";
                    case "InUse" -> "IN_USE";
                    default -> row.get("State");
                };
        return new Bike(
                "EB-1",
                place,
                fault.equals("OtherType") ? "CARGO_BIKE" : "ELECTRIC_BIKE",
                state,
                !fault.equals("Inactive"),
                reading(row));
    }

    private static Reading reading(Row row) {
        switch (row.get("Fault")) {
            case "Battery19":
                return Reading.of(19, 5);
            case "Battery0":
                return Reading.of(0, 5);
            case "Stale51":
                return Reading.of(80, 51);
            case "StaleReceived":
                return new Reading(80, 5, 51);
            case "NeverReported":
                return null;
            default:
                break;
        }
        if (!row.values().containsKey("Battery")) {
            return Reading.of(80, 5);
        }
        int battery = Integer.parseInt(row.get("Battery"));
        return switch (row.get("Reading")) {
            case "Age49" -> Reading.of(battery, 49);
            case "Age50" -> Reading.of(battery, 50);
            case "Age51" -> Reading.of(battery, 51);
            case "ReceivedLate" -> new Reading(battery, 5, 51);
            case "Never" -> null;
            default -> throw unknown(row, "Reading");
        };
    }

    private static void previous(Row row, int start, int end, List<Slot> slots) {
        String status = row.get("PrevStatus");
        switch (row.get("Fault")) {
            case "PreviousOneMinuteShort" ->
                    slots.add(booking(start - 60, start - FROZEN + 1).withStatus(status));
            case "PreviousStillRunning" ->
                    slots.add(booking(start - 60, start + 1).withStatus(status));
            default -> {
                switch (row.get("Previous")) {
                    case "None" -> {}
                    case "ReadyExactlyAtStart" ->
                            slots.add(booking(start - 60, start - FROZEN).withStatus(status));
                    case "ReadyOneMinuteEarlier" ->
                            slots.add(booking(start - 60, start - FROZEN - 1).withStatus(status));
                    case "RestedOneHour" ->
                            slots.add(booking(start - 90, start - 60).withStatus(status));
                    case "CancelledOverlap" ->
                            slots.add(booking(start - 5, end).withStatus("CANCELLED"));
                    case "ReleasedOverlap" ->
                            slots.add(booking(start - 5, end).withStatus("RELEASED"));
                    default -> throw unknown(row, "Previous");
                }
            }
        }
    }

    /** The request's own buffer is the current rule, not the one stored with other bookings. */
    private static void next(Row row, int start, int end, Rules rules, List<Slot> slots) {
        int ready = end + rules.turnaround();
        switch (row.get("Fault")) {
            case "NextOneMinuteShort" -> slots.add(booking(ready - 1, ready + 60));
            case "NextInside" -> slots.add(booking(start, start + 1));
            default -> {
                switch (row.get("Next")) {
                    case "None" -> {}
                    case "ExactlyAfterTurnaround" -> slots.add(booking(ready, ready + 60));
                    case "OneMinuteLater" -> slots.add(booking(ready + 1, ready + 60));
                    case "CancelledOverlap" ->
                            slots.add(booking(start, ready + 60).withStatus("CANCELLED"));
                    default -> throw unknown(row, "Next");
                }
            }
        }
    }

    private static void rival(Row row, int start, int end, List<Bike> bikes, List<Slot> slots) {
        int index = bikes.size();
        Bike other = Bike.at(Place.REQUESTED, "EB-2").withReading(Reading.of(100, 5));
        switch (row.get("Rival")) {
            case "None" -> {}
            case "MoreCharge" -> bikes.add(other);
            case "MoreChargeRested10", "MoreChargeRested59", "MoreChargeRested60" -> {
                int rest =
                        Integer.parseInt(row.get("Rival").substring("MoreChargeRested".length()));
                bikes.add(other);
                slots.add(Slot.confirmed(index, false, start - rest - 30, start - rest));
            }
            case "Busy" -> {
                bikes.add(other);
                slots.add(Slot.confirmed(index, false, start, end));
            }
            default -> throw unknown(row, "Rival");
        }
        switch (row.get("Healthy")) {
            case "None" -> {}
            case "SameHub" -> bikes.add(other);
            case "OtherHub" -> bikes.add(Bike.at(Place.NEAR, "EB-3"));
            default -> throw unknown(row, "Healthy");
        }
    }

    private static int quota(Row row, int start, int end, List<Slot> slots) {
        switch (row.get("Fault")) {
            case "QuotaFull":
                slots.add(Slot.confirmed(QUOTA_BIKE, true, start - 10, end + 10));
                return 1;
            case "QuotaFullFirstMinute":
                slots.add(Slot.confirmed(QUOTA_BIKE, true, start - 60, start + 1));
                return 1;
            case "QuotaFullLastMinute":
                slots.add(Slot.confirmed(QUOTA_BIKE, true, end - 1, end + 60));
                return 1;
            default:
                break;
        }
        switch (row.get("Quota")) {
            case "Ample":
                return 9;
            case "OnePlaceLeft":
                slots.add(Slot.confirmed(QUOTA_BIKE, true, start, end));
                return 2;
            case "EndsAtStart":
                slots.add(Slot.confirmed(QUOTA_BIKE, true, start - 60, start));
                return 1;
            case "StartsAtEnd":
                slots.add(Slot.confirmed(QUOTA_BIKE, true, end, end + 30));
                return 1;
            case "TwoInSequence":
                int middle = start + (end - start) / 2;
                slots.add(Slot.confirmed(QUOTA_BIKE, true, start - 30, middle));
                slots.add(Slot.confirmed(SECOND_QUOTA_BIKE, true, middle, end + 30));
                return 2;
            default:
                throw unknown(row, "Quota");
        }
    }

    /** A colleague's booking of EB-1 from another department, so that it never uses the quota. */
    private static Slot booking(int start, int end) {
        return Slot.confirmed(0, false, start, end).withTurnaround(FROZEN);
    }

    private static IllegalArgumentException unknown(Row row, String parameter) {
        return new IllegalArgumentException(parameter + " = " + row.get(parameter));
    }
}
