package pt.ua.workwheels.telemetry.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Outbound port, decision E2 (WW-28): the faults of an applied reading are recorded here in the
 * same transaction as the reading, and maintenance opens the tickets from them later. Telemetry
 * never calls maintenance.
 */
public interface FaultOutbox {
    /**
     * Records one waiting fault per entry. An entry replaces the waiting fault of the same vehicle
     * and category only when this reading is newer.
     */
    void record(
            UUID vehicleId,
            String hubId,
            Instant observedAt,
            List<FaultCatalog.Entry> faults,
            Instant receivedAt);
}
