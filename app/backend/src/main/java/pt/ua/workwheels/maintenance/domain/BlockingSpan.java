package pt.ua.workwheels.maintenance.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/**
 * One blocking ticket of a vehicle, as the release decision needs it (W35-D6): when it was opened,
 * when it was resolved (null while unresolved), and whether telemetry reported its fault (it was
 * opened or raised by telemetry).
 */
public record BlockingSpan(Instant openedAt, Instant resolvedAt, boolean fromTelemetry) {
    /** The actor telemetry writes on the tickets it opens or raises (WW-28). */
    public static final String TELEMETRY_ACTOR = "telemetry";

    /**
     * The current maintenance is the run of blocking tickets that overlap, back from the newest: a
     * ticket belongs to it if it is unresolved or was resolved after the run had started, which is
     * when one of its tickets was opened. A ticket resolved before the run started was a release of
     * its own (or the vehicle was kept by a fault, which only the fleet manager lifts, W35-D10).
     */
    public static boolean telemetryInCurrentMaintenance(List<BlockingSpan> spans) {
        List<BlockingSpan> rest = new ArrayList<>(spans);
        Instant start = null;
        boolean telemetry = false;
        for (Iterator<BlockingSpan> it = rest.iterator(); it.hasNext(); ) {
            BlockingSpan span = it.next();
            if (span.resolvedAt() == null) {
                start = start == null || span.openedAt().isBefore(start) ? span.openedAt() : start;
                telemetry |= span.fromTelemetry();
                it.remove();
            }
        }
        Instant newestResolution =
                rest.stream()
                        .map(BlockingSpan::resolvedAt)
                        .max(Comparator.naturalOrder())
                        .orElse(null);
        if (start == null) {
            if (newestResolution == null) {
                return false;
            }
            // Every ticket is resolved: the run ends with the newest resolution.
            BlockingSpan last =
                    rest.stream()
                            .filter(s -> s.resolvedAt().equals(newestResolution))
                            .findFirst()
                            .orElseThrow();
            start = last.openedAt();
        }
        boolean grew = true;
        while (grew) {
            grew = false;
            for (Iterator<BlockingSpan> it = rest.iterator(); it.hasNext(); ) {
                BlockingSpan span = it.next();
                if (!span.resolvedAt().isBefore(start)) {
                    if (span.openedAt().isBefore(start)) {
                        start = span.openedAt();
                    }
                    telemetry |= span.fromTelemetry();
                    it.remove();
                    grew = true;
                }
            }
        }
        return telemetry;
    }
}
