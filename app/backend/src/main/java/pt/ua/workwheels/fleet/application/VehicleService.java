package pt.ua.workwheels.fleet.application;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pt.ua.workwheels.fleet.api.MaintenanceChange;
import pt.ua.workwheels.fleet.api.PlacementResult;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.fleet.api.VehicleSnapshot;
import pt.ua.workwheels.fleet.api.VehicleTicketGuard;
import pt.ua.workwheels.fleet.api.VehicleWithdrawn;
import pt.ua.workwheels.fleet.domain.LifecycleCause;
import pt.ua.workwheels.fleet.domain.LifecycleTransition;
import pt.ua.workwheels.fleet.domain.Vehicle;
import pt.ua.workwheels.fleet.domain.VehicleHasUnresolvedTicketsException;
import pt.ua.workwheels.fleet.domain.VehicleLifecycleLog;
import pt.ua.workwheels.fleet.domain.VehicleNotFoundException;
import pt.ua.workwheels.fleet.domain.VehicleRepository;
import pt.ua.workwheels.fleet.domain.VehicleState;
import pt.ua.workwheels.fleet.domain.VehicleVersionConflictException;
import pt.ua.workwheels.organization.api.FleetSizeLock;

@Service
@Transactional
public class VehicleService {
    private static final Logger log = LoggerFactory.getLogger(VehicleService.class);
    private final VehicleRepository vehicles;
    private final VehiclePlacementService placement;
    private final VehicleLifecycleLog history;
    private final VehicleTicketGuard tickets;
    private final FleetSizeLock fleetSize;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public VehicleService(
            VehicleRepository vehicles,
            VehiclePlacementService placement,
            VehicleLifecycleLog history,
            VehicleTicketGuard tickets,
            FleetSizeLock fleetSize,
            ApplicationEventPublisher events,
            Clock clock) {
        this.vehicles = vehicles;
        this.placement = placement;
        this.history = history;
        this.tickets = tickets;
        this.fleetSize = fleetSize;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Initial placement over HTTP (WW-105): opens the transaction the placement operation needs,
     * under the caller's scope bound by the web filter.
     */
    public PlacementResult placeFromOperatorLocation(UUID vehicleId, UUID hubId) {
        return placement.placeFromOperatorLocation(vehicleId, hubId);
    }

    public Vehicle register(
            String identifier, String type, Map<String, String> attributes, String actorSubject) {
        return insert(Vehicle.register(identifier, type, attributes), actorSubject);
    }

    /** WW-91 (FR-001): {@code actorSubject} is the operator, recorded in the history. */
    public Vehicle activate(UUID id, Long expectedVersion, String actorSubject) {
        Vehicle current = locked(id);
        return change(
                current, current.activate(expectedVersion), LifecycleCause.ACTIVATE, actorSubject);
    }

    /** FR-003; tells booking after commit (C2). The vehicle row is the only lock (XD-17). */
    public Vehicle deactivate(UUID id, Long expectedVersion, String actorSubject) {
        Vehicle current = locked(id);
        Vehicle next = current.deactivate(expectedVersion);
        Vehicle saved = change(current, next, LifecycleCause.DEACTIVATE, actorSubject);
        if (next != current) {
            withdrawn(saved, VehicleWithdrawn.Reason.DEACTIVATED);
        }
        return saved;
    }

    /**
     * FR-006 / WW-33 Q12: allocation and hub are kept until {@link #confirmRemoval}; a relocation
     * not yet in transit blocks retirement so it cannot get stuck before start.
     */
    public Vehicle retire(UUID id, Long expectedVersion, String actorSubject) {
        boolean openRelocation = tickets.lockAndHasOpenRelocation(id);
        Vehicle current = locked(id);
        if (openRelocation && current.relocatingToHubId() == null) {
            throw new VehicleHasUnresolvedTicketsException();
        }
        Vehicle saved =
                change(
                        current,
                        current.retire(expectedVersion),
                        LifecycleCause.RETIRE,
                        actorSubject);
        withdrawn(saved, VehicleWithdrawn.Reason.RETIRED);
        return saved;
    }

    /**
     * FR-006a (XD-12, XD-17): organization (F changes) → maintenance lock of the vehicle → vehicle
     * row. The organization is read first without loading the vehicle, so that the row read under
     * the lock is the committed one.
     */
    public Vehicle confirmRemoval(UUID id, Long expectedVersion, String actorSubject) {
        UUID organization = vehicles.organizationOf(id).orElse(null);
        if (organization != null) {
            fleetSize.lockForFleetSizeChange(organization);
        }
        boolean unresolved = !tickets.lockAndFindWithUnresolvedTickets(List.of(id)).isEmpty();
        Vehicle current = locked(id);
        Vehicle removed = current.confirmRemoval(expectedVersion);
        if (removed == current) {
            return current;
        }
        if (!Objects.equals(current.organizationId(), organization)) {
            throw new VehicleVersionConflictException();
        }
        if (unresolved || current.relocatingToHubId() != null) {
            throw new VehicleHasUnresolvedTicketsException();
        }
        return change(current, removed, LifecycleCause.DEALLOCATED, actorSubject);
    }

    /**
     * WW-13: one allocated vehicle, through the same path as every change, so its row and its
     * {@code ALLOCATED} history entry commit together. The caller holds the vehicle's row lock and
     * has checked eligibility and capacity.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void allocate(Vehicle locked, UUID organizationId, String actorSubject) {
        change(locked, locked.allocatedTo(organizationId), LifecycleCause.ALLOCATED, actorSubject);
    }

    private Vehicle locked(UUID id) {
        return vehicles.findByIdForUpdate(id).orElseThrow(VehicleNotFoundException::new);
    }

    private Vehicle insert(Vehicle vehicle, String actorSubject) {
        Vehicle saved = vehicles.insert(vehicle);
        history.append(
                LifecycleTransition.of(
                        null, saved, LifecycleCause.REGISTER, actorSubject, null, clock.instant()));
        return saved;
    }

    private Vehicle change(
            Vehicle before, Vehicle after, LifecycleCause cause, String actorSubject) {
        return change(before, after, cause, actorSubject, null);
    }

    /**
     * The one path that changes a vehicle's state, flag or organization: the row and its history
     * entry are written in the same transaction (FR-010). An unchanged vehicle writes neither. The
     * time is taken here, after the vehicle was read, so it follows the version order.
     */
    private Vehicle change(
            Vehicle before,
            Vehicle after,
            LifecycleCause cause,
            String actorSubject,
            UUID ticketId) {
        if (after == before) {
            return before;
        }
        Vehicle saved = vehicles.update(after);
        if (LifecycleTransition.recorded(before, saved)) {
            history.append(
                    LifecycleTransition.of(
                            before, saved, cause, actorSubject, ticketId, clock.instant()));
        }
        return saved;
    }

    /**
     * C2: only after commit. A consumer that fails cannot undo the change nor fail the request: the
     * persisted state is what a recovery sweep reads (FR-018).
     */
    private void withdrawn(Vehicle vehicle, VehicleWithdrawn.Reason reason) {
        VehicleWithdrawn event =
                new VehicleWithdrawn(
                        vehicle.id(),
                        vehicle.organizationId(),
                        reason,
                        clock.instant(),
                        vehicle.version());
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        try {
                            events.publishEvent(event);
                        } catch (RuntimeException e) {
                            log.warn(
                                    "A consumer of the withdrawal of vehicle {} failed",
                                    event.vehicleId(),
                                    e);
                        }
                    }
                });
    }

    public Vehicle edit(
            UUID id,
            String identifier,
            String type,
            Map<String, String> attributes,
            Long expectedVersion) {
        Vehicle current = vehicles.findById(id).orElseThrow(VehicleNotFoundException::new);
        return vehicles.update(current.edit(identifier, type, attributes, expectedVersion));
    }

    @Transactional(readOnly = true)
    public List<Vehicle> list(UUID organizationScope) {
        return organizationScope == null
                ? vehicles.findAll()
                : vehicles.findByOrganization(organizationScope);
    }

    /** A vehicle outside the scope is reported as not found so its existence does not leak. */
    @Transactional(readOnly = true)
    public Vehicle get(UUID id, UUID organizationScope) {
        return vehicles.findById(id)
                .filter(v ->
                        organizationScope == null || organizationScope.equals(v.organizationId()))
                .orElseThrow(VehicleNotFoundException::new);
    }

    /** System-facing: reached through SystemFleetApi, which supplies the tenant scope. */
    @Transactional(readOnly = true)
    public Optional<VehicleRef> findByIdentifier(String identifier) {
        return vehicles.findByIdentifier(identifier == null ? "" : identifier.trim())
                .map(v -> new VehicleRef(v.id(), v.identifier()));
    }

    /** System-facing: reached through SystemFleetApi, which supplies the tenant scope. */
    @Transactional(readOnly = true)
    public Optional<VehicleSnapshot> snapshot(UUID vehicleId) {
        return vehicles.findById(vehicleId)
                .map(v ->
                        new VehicleSnapshot(
                                v.id(),
                                v.identifier(),
                                v.state().name(),
                                v.active(),
                                v.organizationId()));
    }

    /**
     * WW-116 (W116-F-26): the snapshot with the vehicle row locked for the rest of the caller's
     * transaction, so the organization and state it shows cannot change before that transaction
     * commits, and a later move of the same row in it cannot lose an optimistic race.
     */
    public Optional<VehicleSnapshot> snapshotForUpdate(UUID vehicleId) {
        return vehicles.findByIdForUpdate(vehicleId)
                .map(v ->
                        new VehicleSnapshot(
                                v.id(),
                                v.identifier(),
                                v.state().name(),
                                v.active(),
                                v.organizationId()));
    }

    /**
     * Synthetic data loading, reached through SystemFleetApi (system tenant scope). A vehicle with
     * a hub is placed through the same BR11 check as any placement and then activated: a seed-only
     * path, not the product activation (WW-91; WW-105 FR-019, D-WW105-21).
     */
    public VehicleRef registerIfAbsent(
            String identifier,
            String type,
            Map<String, String> attributes,
            UUID organizationId,
            UUID hubId) {
        if (hubId != null && organizationId == null) {
            throw new IllegalArgumentException("Only an allocated vehicle can be at a hub");
        }
        String key = identifier == null ? "" : identifier.trim();
        Optional<Vehicle> existing = vehicles.findByIdentifier(key);
        Vehicle v =
                existing.orElseGet(() ->
                        insert(
                                Vehicle.register(identifier, type, attributes)
                                        .allocatedTo(organizationId),
                                null));
        // Identifiers are globally unique: a vehicle of another dataset must never be silently
        // adopted. What identifies the dataset is the organization the vehicle was registered
        // into, not the one it is in now: removal (WW-91) and allocation (WW-13) move it.
        UUID origin =
                history.originOf(v.id())
                        .orElse(new VehicleLifecycleLog.Origin(v.organizationId()))
                        .organizationId();
        if (!Objects.equals(origin, organizationId)) {
            throw new IllegalStateException(
                    "Vehicle " + identifier + " was registered into another organization");
        }
        // Same origin is not enough: an existing vehicle edited by a user (type or attributes) is
        // not the seeded inventory, and the loader must not report success over drifted data.
        if (!v.type().name().equals(type) || !v.attributes().equals(attributes)) {
            throw new IllegalStateException(
                    "Vehicle "
                            + identifier
                            + " already exists with a different type or attributes (another seed"
                            + " profile or a user change); load this profile into a fresh or reset"
                            + " database");
        }
        if (existing.isEmpty() && hubId != null) {
            Vehicle locked = placement.lockVehicle(v.id()).orElseThrow();
            PlacementResult.Outcome placed = placement.placeForSeed(locked, hubId);
            if (placed != PlacementResult.Outcome.PLACED) {
                throw new IllegalStateException(
                        "Vehicle "
                                + identifier
                                + " could not be placed at hub "
                                + hubId
                                + ": "
                                + placed);
            }
            Vehicle placedVehicle = vehicles.findById(v.id()).orElseThrow();
            v =
                    change(
                            placedVehicle,
                            placedVehicle.activatedForSeed(),
                            LifecycleCause.ACTIVATE,
                            null);
        }
        // An existing vehicle's organization, current hub, state and active flag are operational
        // state (allocation, trips, relocation, withdrawal): never checked and never restored.
        return new VehicleRef(v.id(), v.identifier());
    }

    /**
     * Same rule as {@link #markUnderMaintenance} except that a vehicle in use is left alone. The
     * row is locked for the rest of the caller's transaction even when nothing changes (W35-D8):
     * the release of a resolved ticket locks the same row before it reads telemetry, so a blocking
     * fault stored in this transaction is either seen by that release or blocks the vehicle after
     * it.
     */
    public void markUnderMaintenanceUnlessInUse(UUID vehicleId, MaintenanceChange cause) {
        Vehicle current = locked(vehicleId);
        if (current.state() == VehicleState.IN_USE) {
            return;
        }
        Vehicle next = current.markUnderMaintenance();
        Vehicle saved =
                change(
                        current,
                        next,
                        LifecycleCause.BLOCKING_FAULT,
                        cause.actorSubject(),
                        cause.ticketId());
        // WW-32 AC2/AC4 (and WW-28 AC2/AC3): a blocking fault tells booking after commit, like a
        // deactivation, so the vehicle's future bookings move now instead of at the next sweep
        // (booking runs that move on its own thread, see VehicleWithdrawnListener).
        if (next != current) {
            withdrawn(saved, VehicleWithdrawn.Reason.BLOCKED);
        }
    }

    /**
     * WW-35: MAINTENANCE becomes AVAILABLE (see {@link Vehicle#releaseFromMaintenance}). The row is
     * locked for the rest of the transaction, so the update cannot lose an optimistic race and a
     * caller that joins its own transaction keeps its decision and this move atomic. True when the
     * vehicle was moved.
     */
    public boolean releaseFromMaintenance(UUID vehicleId, MaintenanceChange cause) {
        Vehicle current = locked(vehicleId);
        Vehicle released = current.releaseFromMaintenance();
        if (released == current) {
            return false;
        }
        change(
                current,
                released,
                LifecycleCause.MAINTENANCE_RELEASED,
                cause.actorSubject(),
                cause.ticketId());
        return true;
    }

    public void markUnderMaintenance(UUID vehicleId) {
        Vehicle current = locked(vehicleId);
        change(current, current.markUnderMaintenance(), LifecycleCause.BLOCKING_FAULT, null);
    }
}
