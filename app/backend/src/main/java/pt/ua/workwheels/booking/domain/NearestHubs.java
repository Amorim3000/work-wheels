package pt.ua.workwheels.booking.domain;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Deterministic, read-only alternatives for a full return hub (FR-008). */
public final class NearestHubs {
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;

    private NearestHubs() {}

    public record Hub(
            UUID id,
            UUID organizationId,
            String name,
            double latitude,
            double longitude,
            int freePlaces) {}

    public record Result(UUID hubId, String name, int freePlaces, long distanceMeters) {}

    public static List<Result> closest(
            List<Hub> hubs,
            UUID organizationId,
            UUID refusedHubId,
            double latitude,
            double longitude) {
        return hubs.stream()
                .filter(hub -> hub.organizationId().equals(organizationId))
                .filter(hub -> !hub.id().equals(refusedHubId))
                .filter(hub -> hub.freePlaces() > 0)
                .map(hub ->
                        new Result(
                                hub.id(),
                                hub.name(),
                                hub.freePlaces(),
                                distanceMeters(
                                        latitude, longitude, hub.latitude(), hub.longitude())))
                .sorted(
                        Comparator.comparingLong(Result::distanceMeters)
                                .thenComparing(Result::name)
                                .thenComparing(result -> result.hubId().toString()))
                .limit(3)
                .toList();
    }

    private static long distanceMeters(
            double latitude1, double longitude1, double latitude2, double longitude2) {
        double lat1 = Math.toRadians(latitude1);
        double lat2 = Math.toRadians(latitude2);
        double dLat = Math.toRadians(latitude2 - latitude1);
        double dLon = Math.toRadians(longitude2 - longitude1);
        double a =
                Math.sin(dLat / 2) * Math.sin(dLat / 2)
                        + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return Math.round(2 * EARTH_RADIUS_METERS * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)));
    }
}
